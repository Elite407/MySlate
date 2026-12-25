package com.olp.controller;

import com.olp.dto.AuthResponse;
import com.olp.service.DemoFamilyService;
import com.olp.service.ParentalConsentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Public endpoints around signing in: what this server offers, the demo family and the consent email link. */
@RestController
@RequestMapping("/api/auth")
public class FamilyAccessController {

    private final DemoFamilyService demo;
    private final ParentalConsentService consent;
    private final String googleClientId;

    public FamilyAccessController(DemoFamilyService demo, ParentalConsentService consent,
                                  @Value("${app.google.client-id:${GOOGLE_CLIENT_ID:}}") String googleClientId) {
        this.demo = demo;
        this.consent = consent;
        this.googleClientId = googleClientId == null ? "" : googleClientId.trim();
    }

    /** The Google client id is public by design; serving it here keeps the website and server from disagreeing. */
    public record SignInOptions(String googleClientId, boolean demo) {}

    public record ConfirmConsentRequest(String token) {}

    @GetMapping("/options")
    public SignInOptions options() {
        return new SignInOptions(googleClientId, demo.isEnabled());
    }

    @PostMapping("/demo")
    public AuthResponse demo() {
        return demo.signIn();
    }

    @PostMapping("/parent-consent/confirm")
    public Map<String, String> confirmConsent(@RequestBody ConfirmConsentRequest request) {
        consent.confirm(request.token());
        return Map.of("message", "Thank you. Your consent is confirmed.");
    }
}
