package com.olp.controller;

import com.olp.dto.ReadingCheckRequest;
import com.olp.dto.ReadingCheckResponse;
import com.olp.entity.ChildProfile;
import com.olp.entity.ChildSafetyEvent;
import com.olp.entity.Course;
import com.olp.entity.Question;
import com.olp.entity.QuestionSubtopic;
import com.olp.entity.Subtopic;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.QuestionRepository;
import com.olp.repository.QuestionSubtopicRepository;
import com.olp.repository.SubtopicRepository;
import com.olp.security.ChildPrincipal;
import com.olp.service.AiGuardrailService;
import com.olp.service.AttemptEvidence;
import com.olp.service.ChildSafetyService;
import com.olp.service.K3MisconceptionClassifier;
import com.olp.service.MasteryService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Option B Phase 4B (#19, #39): Voice-First Reading Coach.
 * Zero raw audio is uploaded or persisted: recognized text is screened through child-safety
 * guardrails (logged under VOICE_INPUT), matched as a WHOLE word against the server-side answer key,
 * and recorded in MasteryService so reading skills surface on the parent dashboard.
 */
@RestController
@RequestMapping("/api/slate/reading")
public class SlateReadingController {

    static final String CATEGORY_READING = "K-3 Reading";

    private final AiGuardrailService guardrailService;
    private final ChildSafetyService childSafetyService;
    private final ChildProfileRepository childProfileRepository;
    private final QuestionRepository questionRepository;
    private final SubtopicRepository subtopicRepository;
    private final QuestionSubtopicRepository questionSubtopicRepository;
    private final MasteryService masteryService;

    public record StudioPromptDto(Integer questionId, String promptText, String targetWord, String band, String skillName) {}

    @Autowired
    public SlateReadingController(AiGuardrailService guardrailService,
                                  ChildSafetyService childSafetyService,
                                  ChildProfileRepository childProfileRepository,
                                  QuestionRepository questionRepository,
                                  SubtopicRepository subtopicRepository,
                                  QuestionSubtopicRepository questionSubtopicRepository,
                                  MasteryService masteryService) {
        this.guardrailService = guardrailService;
        this.childSafetyService = childSafetyService;
        this.childProfileRepository = childProfileRepository;
        this.questionRepository = questionRepository;
        this.subtopicRepository = subtopicRepository;
        this.questionSubtopicRepository = questionSubtopicRepository;
        this.masteryService = masteryService;
    }

    public SlateReadingController(AiGuardrailService guardrailService,
                                  ChildSafetyService childSafetyService,
                                  ChildProfileRepository childProfileRepository) {
        this(guardrailService, childSafetyService, childProfileRepository, null, null, null, null);
    }

    @GetMapping("/prompts")
    @Transactional(readOnly = true)
    public List<StudioPromptDto> listPrompts(@AuthenticationPrincipal ChildPrincipal learner) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        ChildProfile child = childProfileRepository.findByIdAndParentId(learner.childProfileId(), learner.parentId())
                .orElse(null);
        return loadPromptsForCategory(CATEGORY_READING, child, subtopicRepository, questionSubtopicRepository, masteryService);
    }

    @PostMapping("/check")
    @Transactional
    public ReadingCheckResponse checkReadAloud(@AuthenticationPrincipal ChildPrincipal learner,
                                               @Valid @RequestBody ReadingCheckRequest request) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        String ageBand = AiGuardrailService.normalizeAgeBand(learner.ageBand());
        ChildProfile child = childProfileRepository.findByIdAndParentId(learner.childProfileId(), learner.parentId())
                .orElse(null);

        Question dbQuestion = null;
        String target = request.targetWord().trim().toLowerCase(Locale.ROOT);
        if (request.questionId() != null && questionRepository != null) {
            dbQuestion = questionRepository.findByIdWithDetails(request.questionId()).orElse(null);
            if (dbQuestion != null) {
                if (dbQuestion.getCourse() == null || !CATEGORY_READING.equalsIgnoreCase(dbQuestion.getCourse().getCategory())) {
                    throw new IllegalArgumentException("Prompt does not belong to K-3 Reading");
                }
                if (dbQuestion.getCorrectAnswer() != null && !dbQuestion.getCorrectAnswer().isBlank()) {
                    target = dbQuestion.getCorrectAnswer().trim().toLowerCase(Locale.ROOT);
                }
            }
        }

        AiGuardrailService.GuardrailCheckResult guard = guardrailService.guardAndScrubInput(
                request.spokenText(), List.of(), true, true, target);

        if (guard.personalInfoDisclosed()) {
            childSafetyService.record(child, null, ChildSafetyEvent.CATEGORY_PERSONAL_INFO,
                    ChildSafetyService.SOURCE_VOICE_INPUT);
        }
        if (guard.blocked()) {
            String category = ChildSafetyService.categoryForGuardrailReason(guard.reasonCode());
            if (category != null) {
                childSafetyService.record(child, null, category, ChildSafetyService.SOURCE_VOICE_INPUT);
            }
            // Safety-blocked attempts never update mastery (#39).
            return new ReadingCheckResponse(false, "GUARDRAIL_BLOCKED", guard.safeMessage(),
                    "", true, guard.reasonCode(), guard.pauseSession());
        }

        String spoken = request.spokenText().trim().toLowerCase(Locale.ROOT);
        boolean matchedWholeWord = matchesWholeWord(spoken, target);

        if (matchedWholeWord) {
            recordMastery(child, dbQuestion, true, request.responseSeconds(), null);
            return new ReadingCheckResponse(true, null, "Lovely reading! You sounded that out just right.",
                    phonemeTipFor(target, null), false, null, false);
        }

        K3MisconceptionClassifier.Classification diag = K3MisconceptionClassifier.shared()
                .classify("Read " + target, spoken, target, "Early Reading");

        String tag = diag != null ? diag.misconceptionTag() : "READING_RETRY";
        String rawHint = diag != null && diag.childHint() != null && !diag.childHint().isBlank()
                ? diag.childHint()
                : "Let’s stretch out each sound slowly and try again!";
        String safeHint = guardrailService.enforceChildSafeOutput(rawHint, true, target, ageBand);

        recordMastery(child, dbQuestion, false, request.responseSeconds(), tag);
        return new ReadingCheckResponse(false, tag, safeHint, phonemeTipFor(target, tag), false, null, false);
    }

    private void recordMastery(ChildProfile child, Question question, boolean correct, Integer responseSeconds, String tag) {
        if (masteryService == null || child == null || question == null) {
            return;
        }
        Integer safeSeconds = (responseSeconds != null && responseSeconds >= 0)
                ? Math.min(responseSeconds, 3600)
                : null;
        masteryService.recordOutcome(
                MasteryService.Learner.child(child),
                question,
                correct ? BigDecimal.ONE : BigDecimal.ZERO,
                safeSeconds,
                AttemptEvidence.CAREFUL,
                tag);
    }

    static boolean matchesWholeWord(String spoken, String target) {
        if (spoken == null || target == null || target.isBlank()) {
            return false;
        }
        return Pattern.compile("(?<![a-z])" + Pattern.quote(target) + "(?![a-z])").matcher(spoken).find();
    }

    /** The category's items, best next item for this child first. */
    static List<StudioPromptDto> loadPromptsForCategory(String category,
                                                        ChildProfile child,
                                                        SubtopicRepository subtopicRepository,
                                                        QuestionSubtopicRepository questionSubtopicRepository,
                                                        MasteryService masteryService) {
        if (subtopicRepository == null || questionSubtopicRepository == null || masteryService == null) {
            return List.of();
        }
        List<Course> courses = subtopicRepository.findPublishedCoursesWithBandedSubtopics().stream()
                .filter(c -> category.equalsIgnoreCase(c.getCategory()))
                .toList();
        if (courses.isEmpty()) {
            return List.of();
        }
        List<Subtopic> skills = courses.stream()
                .flatMap(c -> subtopicRepository.findBandedByCourseId(c.getId()).stream())
                .toList();
        List<Integer> skillIds = skills.stream().map(Subtopic::getId).toList();
        if (skillIds.isEmpty()) {
            return List.of();
        }
        List<QuestionSubtopic> links = questionSubtopicRepository.findBySubtopicIds(skillIds);
        List<QuestionSubtopic> usable = links.stream()
                .filter(qs -> qs.getQuestion() != null && qs.getSubtopic() != null)
                .filter(qs -> Boolean.TRUE.equals(qs.getQuestion().getIsLatest())
                        && !Boolean.TRUE.equals(qs.getQuestion().getRequiresManualGrading()))
                .toList();
        return masteryService.rankForPractice(child, usable).stream()
                .map(qs -> new StudioPromptDto(
                        qs.getQuestion().getId(),
                        qs.getQuestion().getQuestionText(),
                        qs.getQuestion().getCorrectAnswer(),
                        qs.getSubtopic().getBand(),
                        qs.getSubtopic().getName()))
                .toList();
    }

    private static String phonemeTipFor(String target, String tag) {
        if ("SILENT_E_OMISSION".equals(tag)) {
            return "Watch for the quiet 'e' at the end — it helps the vowel say its name!";
        }
        if (tag != null && tag.startsWith("DIGRAPH_CONFUSION")) {
            return "Two letters team up to make one special sound together.";
        }
        if (tag != null && tag.startsWith("VOWEL_TEAM_CONFUSION")) {
            return "Remember: when two vowels walk together, try their team sound!";
        }
        if ("SHORT_VOWEL_SWAP".equals(tag)) {
            return "Listen closely to the middle vowel sound — stretch it slowly.";
        }
        if (target.length() <= 5) {
            return "Sound chunks: " + String.join(" · ", target.split(""));
        }
        return "Tap the speaker button to hear the word slowly.";
    }
}
