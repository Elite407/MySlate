package com.olp.controller;

import com.olp.dto.WritingCheckRequest;
import com.olp.dto.WritingCheckResponse;
import com.olp.entity.ChildProfile;
import com.olp.entity.ChildSafetyEvent;
import com.olp.entity.Question;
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

/**
 * Option B Phase 4C (#20, #38, #39): Writing Studio.
 * Zero handwriting photos are uploaded: only the child's spelling text and a local stroke-direction
 * summary are checked, with safety events logged under WRITING_INPUT and valid attempts recorded in MasteryService.
 */
@RestController
@RequestMapping("/api/slate/writing")
public class SlateWritingController {

    static final String CATEGORY_WRITING = "K-3 Writing";

    private final AiGuardrailService guardrailService;
    private final ChildSafetyService childSafetyService;
    private final ChildProfileRepository childProfileRepository;
    private final QuestionRepository questionRepository;
    private final SubtopicRepository subtopicRepository;
    private final QuestionSubtopicRepository questionSubtopicRepository;
    private final MasteryService masteryService;

    @Autowired
    public SlateWritingController(AiGuardrailService guardrailService,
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

    public SlateWritingController(AiGuardrailService guardrailService,
                                  ChildSafetyService childSafetyService,
                                  ChildProfileRepository childProfileRepository) {
        this(guardrailService, childSafetyService, childProfileRepository, null, null, null, null);
    }

    @GetMapping("/prompts")
    @Transactional(readOnly = true)
    public List<SlateReadingController.StudioPromptDto> listPrompts(@AuthenticationPrincipal ChildPrincipal learner) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        ChildProfile child = childProfileRepository.findByIdAndParentId(learner.childProfileId(), learner.parentId())
                .orElse(null);
        return SlateReadingController.loadPromptsForCategory(
                CATEGORY_WRITING, child, subtopicRepository, questionSubtopicRepository, masteryService);
    }

    @PostMapping("/check")
    @Transactional
    public WritingCheckResponse checkWriting(@AuthenticationPrincipal ChildPrincipal learner,
                                             @Valid @RequestBody WritingCheckRequest request) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        String ageBand = AiGuardrailService.normalizeAgeBand(learner.ageBand());
        ChildProfile child = childProfileRepository.findByIdAndParentId(learner.childProfileId(), learner.parentId())
                .orElse(null);

        Question dbQuestion = null;
        String target = normalize(request.targetWord());
        if (request.questionId() != null && questionRepository != null) {
            dbQuestion = questionRepository.findByIdWithDetails(request.questionId()).orElse(null);
            if (dbQuestion != null) {
                if (dbQuestion.getCourse() == null || !CATEGORY_WRITING.equalsIgnoreCase(dbQuestion.getCourse().getCategory())) {
                    throw new IllegalArgumentException("Prompt does not belong to K-3 Writing");
                }
                if (dbQuestion.getCorrectAnswer() != null && !dbQuestion.getCorrectAnswer().isBlank()) {
                    target = normalize(dbQuestion.getCorrectAnswer());
                }
            }
        }

        AiGuardrailService.GuardrailCheckResult guard = guardrailService.guardAndScrubInput(
                request.writtenText(), List.of(), true, true, target);

        if (guard.personalInfoDisclosed()) {
            childSafetyService.record(child, null, ChildSafetyEvent.CATEGORY_PERSONAL_INFO,
                    ChildSafetyService.SOURCE_WRITING_INPUT);
        }
        if (guard.blocked()) {
            String category = ChildSafetyService.categoryForGuardrailReason(guard.reasonCode());
            if (category != null) {
                childSafetyService.record(child, null, category, ChildSafetyService.SOURCE_WRITING_INPUT);
            }
            // Safety-blocked attempts never update mastery (#39).
            return new WritingCheckResponse(false, false, "GUARDRAIL_BLOCKED",
                    guard.safeMessage(), "", true, guard.reasonCode(), guard.pauseSession());
        }

        String written = normalize(request.writtenText());
        String stroke = normalize(request.strokeSummary());
        boolean typed = !written.isEmpty();
        boolean strokeForward = "forward".equals(stroke);
        boolean strokeReversed = "reversed".equals(stroke);
        boolean strokeUnclear = "unclear".equals(stroke);

        if (!typed && !strokeForward && !strokeReversed && !strokeUnclear) {
            return retry("NOTHING_TO_CHECK", "Trace the letter or spell the word first!", target);
        }
        boolean spellingOk = !typed || written.equals(target);
        if (spellingOk && strokeUnclear) {
            return retry("STROKE_UNCLEAR", "I can't see the letter yet. Trace over the big letter slowly!", target);
        }
        if (spellingOk && !strokeReversed) {
            recordMastery(child, dbQuestion, true, request.responseSeconds(), null);
            // Praise only what was actually checked: the spelling, the traced letter, or both.
            String praise = !strokeForward ? "Great spelling!"
                    : typed ? "Great writing! Your letter and your spelling are both right."
                    : "Great tracing! Your letter faces the right way.";
            return new WritingCheckResponse(true, false, null, praise,
                    strokeTipFor(target, null), false, null, false);
        }

        K3MisconceptionClassifier.Classification diag = spellingOk ? null : K3MisconceptionClassifier.shared()
                .classify("Spell " + target, written, target, "Early Writing");
        String tag = diag != null ? diag.misconceptionTag() : (strokeReversed ? "STROKE_DIRECTION_REVERSAL" : "WRITING_RETRY");
        boolean reversal = strokeReversed || (tag != null && tag.startsWith("LETTER_REVERSAL"));
        String rawHint = diag != null && diag.childHint() != null && !diag.childHint().isBlank()
                ? diag.childHint()
                : (strokeReversed ? "Your letter is facing the other way. Look at which side the round part is on!" : "Let’s try spelling that one sound at a time!");
        String safeHint = guardrailService.enforceChildSafeOutput(rawHint, true, target, ageBand);

        recordMastery(child, dbQuestion, false, request.responseSeconds(), tag);
        return new WritingCheckResponse(false, reversal, tag, safeHint, strokeTipFor(target, tag), false, null, false);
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

    private static WritingCheckResponse retry(String tag, String hint, String target) {
        return new WritingCheckResponse(false, false, tag, hint, strokeTipFor(target, tag), false, null, false);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String strokeTipFor(String target, String tag) {
        if ("LETTER_REVERSAL_BD".equals(tag)) {
            return "For 'b': draw the tall bat down first, then bounce the ball to the right!";
        }
        if ("LETTER_REVERSAL_PQ".equals(tag)) {
            return "For 'p': straight line down, then hop up and around to the right.";
        }
        if (target.contains("b")) {
            return "Tip: 'b' has a belly facing right — bat first, then ball!";
        }
        return "Trace slowly from the top dot downward.";
    }
}
