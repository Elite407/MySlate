package com.olp.controller;

import com.olp.dto.AdaptiveAnswerRequest;
import com.olp.dto.AdaptiveAnswerResponse;
import com.olp.dto.AdaptiveNextQuestionResponse;
import com.olp.dto.AdaptiveProbeAnswerRequest;
import com.olp.dto.AdaptiveProbeResponse;
import com.olp.dto.AdaptiveSessionReportResponse;
import com.olp.dto.AdaptiveSessionResponse;
import com.olp.dto.AdaptiveSessionStartRequest;
import com.olp.dto.SlateLearnerResponse;
import com.olp.security.ChildPrincipal;
import com.olp.service.AdaptiveQuizService;
import com.olp.service.ChildProfileService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Option B child studio API. Only child learning-session tokens reach /api/slate/**. Adaptive practice
 * here runs against the child's own profile (child_profile_id), never a users row.
 */
@RestController
@RequestMapping("/api/slate")
public class SlateController {

    private final ChildProfileService childProfileService;
    private final AdaptiveQuizService adaptiveQuizService;

    public SlateController(ChildProfileService childProfileService, AdaptiveQuizService adaptiveQuizService) {
        this.childProfileService = childProfileService;
        this.adaptiveQuizService = adaptiveQuizService;
    }

    @GetMapping("/me")
    public SlateLearnerResponse me(@AuthenticationPrincipal ChildPrincipal learner) {
        return childProfileService.describeLearner(learner);
    }

    @PostMapping("/sessions")
    public ResponseEntity<AdaptiveSessionResponse> startSession(@AuthenticationPrincipal ChildPrincipal learner,
                                                                @Valid @RequestBody AdaptiveSessionStartRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(adaptiveQuizService.startChildSession(learner, request.getCourseId(), request.getTargetLength()));
    }

    /** POST because it saves which question was chosen. Asking again returns the same open question. */
    @PostMapping("/sessions/{sessionId}/questions")
    public AdaptiveNextQuestionResponse next(@AuthenticationPrincipal ChildPrincipal learner, @PathVariable Integer sessionId) {
        return adaptiveQuizService.getNextQuestionForChild(learner, sessionId);
    }

    @PostMapping("/sessions/{sessionId}/answers")
    public AdaptiveAnswerResponse answer(@AuthenticationPrincipal ChildPrincipal learner, @PathVariable Integer sessionId,
                                         @Valid @RequestBody AdaptiveAnswerRequest request) {
        return adaptiveQuizService.submitAnswerForChild(learner, sessionId, request);
    }

    /** The follow-up question that tells two possible misconceptions apart. */
    @PostMapping("/sessions/{sessionId}/probe")
    public AdaptiveProbeResponse probe(@AuthenticationPrincipal ChildPrincipal learner, @PathVariable Integer sessionId,
                                       @Valid @RequestBody AdaptiveProbeAnswerRequest request) {
        return adaptiveQuizService.answerProbeForChild(learner, sessionId, request);
    }

    @PostMapping("/sessions/{sessionId}/complete")
    public AdaptiveSessionReportResponse complete(@AuthenticationPrincipal ChildPrincipal learner,
                                                  @PathVariable Integer sessionId) {
        return adaptiveQuizService.completeChildSession(learner, sessionId);
    }
}
