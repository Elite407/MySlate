package com.olp.controller;

import com.olp.dto.*;
import com.olp.entity.User;
import com.olp.security.SignInCookie;
import com.olp.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Controller for Core User Authentication & Google OAuth SSO.
 * Maintained by Person 1 (Developer A: Identity, JWT & Modern OAuth Provider).
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private SignInCookie signInCookie;

    @Value("${app.frontend-url:${FRONTEND_URL:http://localhost:3000}}")
    private String frontendUrl = "http://localhost:3000";

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Autowired(required = false)
    public void setSignInCookie(SignInCookie signInCookie) {
        this.signInCookie = signInCookie;
    }

    /**
     * POST /api/auth/register
     * Public — direct credentials registration.
     */
    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request,
                                                 HttpServletRequest http, HttpServletResponse reply) {
        AuthResponse response = authService.register(request);
        keepSignedIn(response, http, reply);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * POST /api/auth/login
     * Public — authenticate with Email + Password.
     */
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request,
                                              HttpServletRequest http, HttpServletResponse reply) {
        AuthResponse response = authService.login(request);
        keepSignedIn(response, http, reply);
        return ResponseEntity.ok(response);
    }

    /**
     * GET /api/auth/verify-email?token=...
     * Public — no token header required.
     * FR-I01: Validates an email verification link.
     */
    @GetMapping("/verify-email")
    public ResponseEntity<ApiResponse> verifyEmail(@RequestParam("token") String token) {
        ApiResponse response = authService.verifyEmail(token);
        return ResponseEntity.ok(response);
    }

    /**
     * GET /api/auth/verify-email (browser click from email)
     * Verifies token and redirects browser to the SPA verification banner view.
     */
    @GetMapping(value = "/verify-email", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<Void> verifyEmailFromBrowser(@RequestParam("token") String token) {
        String base = cleanFrontendUrl();
        try {
            ApiResponse res = authService.verifyEmail(token);
            String msg = URLEncoder.encode(res.getMessage() != null ? res.getMessage() : "Email verified.", StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND)
                    .header(HttpHeaders.LOCATION, URI.create(base + "/#verify-email?verified=1&message=" + msg).toString())
                    .build();
        } catch (RuntimeException ex) {
            String err = URLEncoder.encode(ex.getMessage() != null ? ex.getMessage() : "Verification failed.", StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND)
                    .header(HttpHeaders.LOCATION, URI.create(base + "/#verify-email?verify_error=" + err).toString())
                    .build();
        }
    }

    /**
     * POST /api/auth/google
     * Public — authenticate or auto-register via official Google account.
     */
    @PostMapping("/google")
    public ResponseEntity<AuthResponse> loginWithGoogle(@Valid @RequestBody GoogleAuthRequest request,
                                                        HttpServletRequest http, HttpServletResponse reply) {
        AuthResponse response = authService.loginOrRegisterWithGoogle(request);
        keepSignedIn(response, http, reply);
        return ResponseEntity.ok(response);
    }

    /**
     * POST /api/auth/refresh
     * Public — swaps the sign-in cookie for a new short-lived access token.
     */
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest request, HttpServletResponse reply) {
        return signInCookie.renew(request, reply)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(new AuthResponse("Please sign in again", null, null)));
    }

    private void keepSignedIn(AuthResponse signedIn, HttpServletRequest request, HttpServletResponse reply) {
        if (signInCookie != null) signInCookie.start(signedIn, request, reply);
    }

    /**
     * POST /api/auth/logout
     * Authenticated — terminates user session, blacklists token, and clears SecurityContext.
     */
    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(HttpServletRequest request, HttpServletResponse reply) {
        authService.logout(request);
        if (signInCookie != null) signInCookie.end(request, reply);
        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }

    /**
     * GET /api/auth/me
     * Authenticated — returns the currently authenticated user's profile.
     */
    @GetMapping("/me")
    public ResponseEntity<UserResponse> me(Authentication authentication) {
        User currentUser = (User) authentication.getPrincipal();
        UserResponse response = authService.getCurrentUser(currentUser);
        return ResponseEntity.ok(response);
    }

    private String cleanFrontendUrl() {
        String raw = (frontendUrl == null || frontendUrl.isBlank()) ? "http://localhost:3000" : frontendUrl.trim();
        return raw.replaceAll("/+$", "");
    }
}
