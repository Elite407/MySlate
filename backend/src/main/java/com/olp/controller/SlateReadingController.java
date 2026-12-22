package com.olp.controller;

import com.olp.dto.ReadingCheckRequest;
import com.olp.dto.ReadingCheckResponse;
import com.olp.entity.ChildProfile;
import com.olp.entity.ChildSafetyEvent;
import com.olp.repository.ChildProfileRepository;
import com.olp.security.ChildPrincipal;
import com.olp.service.AiGuardrailService;
import com.olp.service.ChildSafetyService;
import com.olp.service.K3MisconceptionClassifier;
import jakarta.validation.Valid;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/**
 * Option B Phase 4B (#19): Voice-First Reading Coach check endpoint.
 * Zero raw audio is uploaded or persisted: only the recognized short word/phrase is screened
 * through child-safety guardrails (logged under VOICE_INPUT) and matched against K-3 phonics rules.
 */
@RestController
@RequestMapping("/api/slate/reading")
public class SlateReadingController {

    private final AiGuardrailService guardrailService;
    private final ChildSafetyService childSafetyService;
    private final ChildProfileRepository childProfileRepository;

    public SlateReadingController(AiGuardrailService guardrailService,
                                  ChildSafetyService childSafetyService,
                                  ChildProfileRepository childProfileRepository) {
        this.guardrailService = guardrailService;
        this.childSafetyService = childSafetyService;
        this.childProfileRepository = childProfileRepository;
    }

    @PostMapping("/check")
    public ReadingCheckResponse checkReadAloud(@AuthenticationPrincipal ChildPrincipal learner,
                                               @Valid @RequestBody ReadingCheckRequest request) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        String ageBand = AiGuardrailService.normalizeAgeBand(learner.ageBand());
        ChildProfile child = childProfileRepository.findByIdAndParentId(learner.childProfileId(), learner.parentId())
                .orElse(null);

        AiGuardrailService.GuardrailCheckResult guard = guardrailService.guardAndScrubInput(
                request.spokenText(), List.of(), true, true, request.targetWord());

        if (guard.personalInfoDisclosed()) {
            childSafetyService.record(child, null, ChildSafetyEvent.CATEGORY_PERSONAL_INFO,
                    ChildSafetyService.SOURCE_VOICE_INPUT);
        }
        if (guard.blocked()) {
            String category = ChildSafetyService.categoryForGuardrailReason(guard.reasonCode());
            if (category != null) {
                childSafetyService.record(child, null, category, ChildSafetyService.SOURCE_VOICE_INPUT);
            }
            return new ReadingCheckResponse(false, "GUARDRAIL_BLOCKED", guard.safeMessage(),
                    "", true, guard.reasonCode(), guard.pauseSession());
        }

        String spoken = request.spokenText().trim().toLowerCase(Locale.ROOT);
        String target = request.targetWord().trim().toLowerCase(Locale.ROOT);
        if (spoken.equals(target) || spoken.contains(target)) {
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

        return new ReadingCheckResponse(false, tag, safeHint, phonemeTipFor(target, tag), false, null, false);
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
