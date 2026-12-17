package com.olp.controller;

import com.olp.dto.SlateLearnerResponse;
import com.olp.security.ChildPrincipal;
import com.olp.service.ChildProfileService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Option B child studio API. Only child learning-session tokens reach /api/slate/**; the adaptive
 * tutoring endpoints move here in Step 3.
 */
@RestController
@RequestMapping("/api/slate")
public class SlateController {

    private final ChildProfileService childProfileService;

    public SlateController(ChildProfileService childProfileService) {
        this.childProfileService = childProfileService;
    }

    @GetMapping("/me")
    public SlateLearnerResponse me(@AuthenticationPrincipal ChildPrincipal learner) {
        return childProfileService.describeLearner(learner);
    }
}
