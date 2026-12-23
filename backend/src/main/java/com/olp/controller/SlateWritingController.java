package com.olp.controller;

import com.olp.dto.WritingCheckRequest;
import com.olp.dto.WritingCheckResponse;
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
 * Option B Phase 4C (#20): Writing Studio check endpoint.
 * Zero handwriting photos are uploaded: only the child's spelling text and a local stroke-direction
 * hint tag are checked, with safety events logged under WRITING_INPUT.
 */
@RestController
@RequestMapping("/api/slate/writing")
public class SlateWritingController {

    private final AiGuardrailService guardrailService;
    private final ChildSafetyService childSafetyService;
    private final ChildProfileRepository childProfileRepository;

    public SlateWritingController(AiGuardrailService guardrailService,
                                  ChildSafetyService childSafetyService,
                                  ChildProfileRepository childProfileRepository) {
        this.guardrailService = guardrailService;
        this.childSafetyService = childSafetyService;
        this.childProfileRepository = childProfileRepository;
    }

    @PostMapping("/check")
    public WritingCheckResponse checkWriting(@AuthenticationPrincipal ChildPrincipal learner,
                                             @Valid @RequestBody WritingCheckRequest request) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        String ageBand = AiGuardrailService.normalizeAgeBand(learner.ageBand());
        ChildProfile child = childProfileRepository.findByIdAndParentId(learner.childProfileId(), learner.parentId())
                .orElse(null);

        AiGuardrailService.GuardrailCheckResult guard = guardrailService.guardAndScrubInput(
                request.writtenText(), List.of(), true, true, request.targetWord());

        if (guard.personalInfoDisclosed()) {
            childSafetyService.record(child, null, ChildSafetyEvent.CATEGORY_PERSONAL_INFO,
                    ChildSafetyService.SOURCE_WRITING_INPUT);
        }
        if (guard.blocked()) {
            String category = ChildSafetyService.categoryForGuardrailReason(guard.reasonCode());
            if (category != null) {
                childSafetyService.record(child, null, category, ChildSafetyService.SOURCE_WRITING_INPUT);
            }
            return new WritingCheckResponse(false, false, "GUARDRAIL_BLOCKED",
                    guard.safeMessage(), "", true, guard.reasonCode(), guard.pauseSession());
        }

        String written = normalize(request.writtenText());
        String target = normalize(request.targetWord());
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

        return new WritingCheckResponse(false, reversal, tag, safeHint, strokeTipFor(target, tag), false, null, false);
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
