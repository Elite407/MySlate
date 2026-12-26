package com.olp.controller;

import com.olp.dto.FamilySubscriptionResponse;
import com.olp.entity.User;
import com.olp.service.DemoFamilyService;
import com.olp.service.FamilyPlanService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The family plan and its simulated checkout. SecurityConfig limits /api/parent/** to parents. */
@RestController
@RequestMapping("/api/parent/subscription")
public class FamilyPlanController {

    private final FamilyPlanService plans;
    private final DemoFamilyService demo;

    public FamilyPlanController(FamilyPlanService plans, DemoFamilyService demo) {
        this.plans = plans;
        this.demo = demo;
    }

    public record PayRequest(String method) {}

    @GetMapping
    public FamilySubscriptionResponse view(@AuthenticationPrincipal User parent) {
        return plans.view(parent);
    }

    @PostMapping("/pay")
    public FamilySubscriptionResponse pay(@AuthenticationPrincipal User parent, @RequestBody PayRequest request) {
        demo.refuseChanges(parent);
        return plans.pay(parent, request.method());
    }

    @PostMapping("/cancel")
    public FamilySubscriptionResponse cancel(@AuthenticationPrincipal User parent) {
        demo.refuseChanges(parent);
        return plans.cancel(parent);
    }

    @PostMapping("/keep")
    public FamilySubscriptionResponse keep(@AuthenticationPrincipal User parent) {
        demo.refuseChanges(parent);
        return plans.keep(parent);
    }

    @PostMapping("/skip-ahead")
    public FamilySubscriptionResponse skipAhead(@AuthenticationPrincipal User parent) {
        demo.refuseChanges(parent);
        return plans.skipAhead(parent);
    }
}
