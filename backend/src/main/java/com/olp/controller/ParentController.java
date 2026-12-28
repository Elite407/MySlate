package com.olp.controller;

import com.olp.dto.ChildProfileRequest;
import com.olp.dto.ChildProfileResponse;
import com.olp.dto.ChildSessionRequest;
import com.olp.dto.ChildSessionResponse;
import com.olp.entity.User;
import com.olp.service.ChildProfileService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Option B: a parent manages their family's zero-PII child profiles and unlocks learning sessions. */
@RestController
@RequestMapping("/api/parent/children")
public class ParentController {

    private final ChildProfileService childProfileService;

    public ParentController(ChildProfileService childProfileService) {
        this.childProfileService = childProfileService;
    }

    private com.olp.service.ParentalConsentService consent;
    private com.olp.service.DemoFamilyService demo;
    private com.olp.service.AiServiceWaker aiService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setConsent(com.olp.service.ParentalConsentService consent) {
        this.consent = consent;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDemo(com.olp.service.DemoFamilyService demo) {
        this.demo = demo;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAiService(com.olp.service.AiServiceWaker aiService) {
        this.aiService = aiService;
    }

    private com.olp.security.ParentLock parentLock;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setParentLock(com.olp.security.ParentLock parentLock) {
        this.parentLock = parentLock;
    }

    private void refuseDemoChanges(User parent) {
        if (demo != null) demo.refuseChanges(parent);
    }

    private void requireConsent(User parent) {
        if (consent != null) consent.requireGranted(parent);
    }

    @GetMapping
    public List<ChildProfileResponse> listChildren(@AuthenticationPrincipal User parent) {
        return childProfileService.listChildren(parent);
    }

    @PostMapping
    public ResponseEntity<ChildProfileResponse> createChild(@AuthenticationPrincipal User parent,
                                                            @RequestBody ChildProfileRequest request) {
        refuseDemoChanges(parent);
        requireConsent(parent);
        return ResponseEntity.status(HttpStatus.CREATED).body(childProfileService.createChild(parent, request));
    }

    @PatchMapping("/{childId}")
    public ChildProfileResponse updateChild(@AuthenticationPrincipal User parent,
                                            @PathVariable Integer childId,
                                            @RequestBody ChildProfileRequest request) {
        refuseDemoChanges(parent);
        return childProfileService.updateChild(parent, childId, request);
    }

    @DeleteMapping("/{childId}")
    public ResponseEntity<Void> archiveChild(@AuthenticationPrincipal User parent, @PathVariable Integer childId) {
        refuseDemoChanges(parent);
        childProfileService.archiveChild(parent, childId);
        return ResponseEntity.noContent().build();
    }

    /** Issues a short-lived token valid only on /api/slate/** for this child, and locks the parent area behind them. */
    @PostMapping("/{childId}/session")
    public ChildSessionResponse startChildSession(@AuthenticationPrincipal User parent,
                                                  @PathVariable Integer childId,
                                                  @RequestBody(required = false) ChildSessionRequest request) {
        requireConsent(parent);
        ChildSessionResponse session = childProfileService.startChildSession(parent, childId, request != null ? request.pin() : null);
        if (parentLock != null) parentLock.lock();
        if (aiService != null) aiService.wake(); // In the background: ready before the first mistake.
        return session;
    }
}
