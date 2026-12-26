package com.olp.controller;

import com.olp.entity.User;
import com.olp.service.DemoFamilyService;
import com.olp.service.FamilyPrivacyService;
import com.olp.service.ParentalConsentService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Consent, export and permanent deletion. SecurityConfig limits /api/parent/** to parents. */
@RestController
@RequestMapping("/api/parent/privacy")
public class ParentPrivacyController {

    private final ParentalConsentService consent;
    private final FamilyPrivacyService privacy;
    private final DemoFamilyService demo;

    public ParentPrivacyController(ParentalConsentService consent, FamilyPrivacyService privacy, DemoFamilyService demo) {
        this.consent = consent;
        this.privacy = privacy;
        this.demo = demo;
    }

    public record ConsentRequest(boolean accepted, String policyVersion) {}

    public record ConfirmRequest(String confirm) {}

    @GetMapping("/consent")
    public ParentalConsentService.ConsentStatus consent(@AuthenticationPrincipal User parent) {
        return consent.status(parent);
    }

    @PostMapping("/consent")
    public ParentalConsentService.ConsentStatus giveConsent(@AuthenticationPrincipal User parent,
                                                            @RequestBody ConsentRequest request) {
        return consent.request(parent, request.accepted(), request.policyVersion());
    }

    @GetMapping("/children")
    public List<FamilyPrivacyService.StoredChild> children(@AuthenticationPrincipal User parent) {
        return privacy.children(parent);
    }

    @GetMapping("/children/{childId}/export")
    public ResponseEntity<Map<String, Object>> export(@AuthenticationPrincipal User parent, @PathVariable Integer childId) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("myslate-child-" + childId + ".json").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(privacy.export(parent, childId));
    }

    @PostMapping("/children/{childId}/delete")
    public ResponseEntity<Void> deleteChild(@AuthenticationPrincipal User parent, @PathVariable Integer childId,
                                            @RequestBody ConfirmRequest request) {
        demo.refuseChanges(parent);
        privacy.deleteChild(parent, childId, request.confirm());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/withdraw-consent")
    public ResponseEntity<Void> withdraw(@AuthenticationPrincipal User parent, @RequestBody ConfirmRequest request) {
        demo.refuseChanges(parent);
        privacy.withdrawConsent(parent, request.confirm());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/delete-account")
    public ResponseEntity<Void> deleteAccount(@AuthenticationPrincipal User parent, @RequestBody ConfirmRequest request) {
        demo.refuseChanges(parent);
        privacy.deleteAccount(parent, request.confirm());
        return ResponseEntity.noContent().build();
    }
}
