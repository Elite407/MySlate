package com.olp.controller;

import com.olp.entity.User;
import com.olp.exception.AccountStatusException;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.UserRepository;
import com.olp.exception.TooManyOtpAttemptsException;
import com.olp.security.AttemptLimiter;
import com.olp.security.ParentLock;
import com.olp.security.UserRoles;
import com.olp.service.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Re-verifies the authenticated parent's password before unlocking the Parent Portal after a child
 * exits the distraction-free learning studio (/slate).
 *
 * <p>Wrong passwords return 403 (never 401) so the frontend's global 401 handler does not wipe the
 * parent's session over a typo. Accounts without a stored password (e.g. SSO-only accounts) receive
 * a clear 400 instructing the parent to sign out and re-authenticate.</p>
 */
@RestController
@RequestMapping("/api/parent")
public class ParentExitController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public ParentExitController(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    private AuthService authService;
    private com.olp.service.DemoFamilyService demo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAuthService(AuthService authService) {
        this.authService = authService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDemo(com.olp.service.DemoFamilyService demo) {
        this.demo = demo;
    }

    private AttemptLimiter attempts;
    private ParentLock parentLock;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAttempts(AttemptLimiter attempts) {
        this.attempts = attempts;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setParentLock(ParentLock parentLock) {
        this.parentLock = parentLock;
    }

    /** Either the account password or a fresh Google sign-in for the same email address. */
    public record VerifyExitRequest(String password, String googleIdToken) {
        public VerifyExitRequest(String password) {
            this(password, null);
        }
    }

    public record VerifyExitResponse(boolean verified) {}

    @PostMapping("/verify-exit")
    @Transactional
    public ResponseEntity<VerifyExitResponse> verifyExit(@AuthenticationPrincipal User principal,
                                                         @RequestBody(required = false) VerifyExitRequest request) {
        if (principal == null || !UserRoles.PARENT.equals(principal.getRole())) {
            throw new AccessDeniedException("Only parent accounts can unlock the family dashboard");
        }

        User parent = userRepository.findById(principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Parent account not found"));

        if (!UserRoles.PARENT.equals(parent.getRole())) {
            throw new AccessDeniedException("Only parent accounts can unlock the family dashboard");
        }

        String status = parent.getAccountStatus();
        if (parent.isDeleted() || "deleted".equalsIgnoreCase(status) || "suspended".equalsIgnoreCase(status)) {
            throw new AccountStatusException("This parent account is not active");
        }

        if (demo != null && demo.isDemo(parent)) {
            return unlocked();
        }

        if (request != null && request.googleIdToken() != null && !request.googleIdToken().isBlank()) {
            if (authService != null && authService.isGoogleAccountOf(parent, request.googleIdToken())) {
                return unlocked();
            }
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "That Google account doesn't match this family. Please choose the one you signed in with.");
        }

        String storedHash = parent.getPasswordHash();
        if (storedHash == null || storedHash.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "No password is set on this account. Please sign out and re-authenticate with your sign-in provider (such as Google).");
        }

        String password = request != null ? request.password() : null;
        if (password == null || password.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please enter your parent account password.");
        }

        // The same limit as signing in, and shared with it: both guess the same password.
        String account = AuthService.accountKey(parent.getEmail());
        if (attempts != null && !attempts.allow(AuthService.PER_ACCOUNT, account)) {
            throw new TooManyOtpAttemptsException("That’s too many tries. Please wait ten minutes, or use Google if you sign in that way.");
        }
        if (!passwordEncoder.matches(password, storedHash)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "That password doesn't match. If you signed in with Google and have not set a password, choose \"Sign out & re-authenticate\" below.");
        }

        if (attempts != null) attempts.reset(AuthService.PER_ACCOUNT, account);
        return unlocked();
    }

    private ResponseEntity<VerifyExitResponse> unlocked() {
        if (parentLock != null) parentLock.unlock();
        return ResponseEntity.ok(new VerifyExitResponse(true));
    }
}
