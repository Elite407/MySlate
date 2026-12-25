package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.InstructorProfile;
import com.olp.entity.User;
import com.olp.exception.AccountStatusException;
import com.olp.exception.DuplicateEmailException;
import com.olp.exception.InvalidCredentialsException;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.InstructorProfileRepository;
import com.olp.repository.UserRepository;
import com.olp.security.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {
    @Autowired
    private GoogleLoginIdentity googleIdentity;

    private static final Logger logger = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final InstructorProfileRepository instructorProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final TokenBlacklistService tokenBlacklistService;
    private final EmailService emailService;
    @Autowired(required = false)
    private com.olp.security.UserSecurityIdentityCache userCache;

    @Value("${app.public-api-url:${PUBLIC_API_URL:http://localhost:8080}}")
    private String publicApiUrl = "http://localhost:8080";

    @Value("${app.frontend-url:${FRONTEND_URL:http://localhost:3000}}")
    private String frontendUrl = "http://localhost:3000";

    @Autowired
    public AuthService(
            UserRepository userRepository,
            InstructorProfileRepository instructorProfileRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil,
            TokenBlacklistService tokenBlacklistService,
            EmailService emailService) {
        this.userRepository = userRepository;
        this.instructorProfileRepository = instructorProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.tokenBlacklistService = tokenBlacklistService != null ? tokenBlacklistService : new TokenBlacklistService();
        this.emailService = emailService;
    }

    public AuthService(
            UserRepository userRepository,
            InstructorProfileRepository instructorProfileRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil) {
        this(userRepository, instructorProfileRepository, passwordEncoder, jwtUtil, new TokenBlacklistService(), null);
    }

    public void setPublicApiUrl(String publicApiUrl) {
        this.publicApiUrl = publicApiUrl;
    }

    public void setFrontendUrl(String frontendUrl) {
        this.frontendUrl = frontendUrl;
    }

    private String cleanBaseUrl(String url, String fallback) {
        if (url == null || url.isBlank()) {
            url = fallback;
        }
        url = url.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    /**
     * Register a new user.
     * Throws DuplicateEmailException if the email already exists.
     * FR-I01: Instructors are registered with pending status, their profile is
     * initialized
     * with expertise & qualification, and an email verification link is dispatched.
     */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        // 1. Normalize and check for duplicate email case-insensitively (BUG-14)
        String cleanEmail = request.getEmail().toLowerCase().trim();
        if (userRepository.existsByEmail(cleanEmail)) {
            throw new DuplicateEmailException("An account with this email already exists");
        }

        String role = request.getRole().toLowerCase().trim();
        if ("admin".equals(role) || "sub_admin".equals(role)) {
            throw new IllegalArgumentException("Cannot self-register as an administrator");
        }

        // 2. Determine initial account status
        // Instructors must undergo administrative approval (FR-A03, FR-I01)
        String initialStatus = "instructor".equals(role) ? "pending" : "active";

        // 3. Hash the password
        String hashedPassword = passwordEncoder.encode(request.getPassword());

        // 4. Create and save the user
        User user = new User(
                request.getName().trim(),
                cleanEmail,
                hashedPassword,
                role,
                initialStatus);
        String normalizedPhone = SmsService.normalizePhoneNumber(request.getPhoneNumber());
        if (normalizedPhone != null) {
            if (userRepository.existsByPhoneNumber(normalizedPhone)) {
                throw new IllegalArgumentException("An account with this mobile number already exists");
            }
            user.setPhoneNumber(normalizedPhone);
        }
        user = userRepository.save(user);

        // 5. FR-I01: If instructor, initialize profile and dispatch email verification
        // link
        if ("instructor".equals(role)) {
            String qual = request.getQualification() != null ? request.getQualification().trim()
                    : request.getQualifications();
            String exp = request.getExpertise() != null ? request.getExpertise().trim() : request.getExpertiseAreas();
            InstructorProfile profile = new InstructorProfile(user, qual, exp, null);
            instructorProfileRepository.save(profile);

            // Generate verification token using JWT authentication setup
            String verificationToken = jwtUtil.generateToken(user.getId(), "VERIFY_EMAIL");
            String verificationLink = cleanBaseUrl(publicApiUrl, "http://localhost:8080") + "/api/auth/verify-email?token=" + verificationToken;

            // Dispatch verification link through email channel & operational log
            if (emailService != null) {
                try {
                    emailService.sendEmailVerificationLinkEmail(user.getEmail(), user.getName(), verificationLink);
                } catch (Exception mailEx) {
                    logger.warn("[EMAIL DISPATCH] Verification email dispatch failed for {}: {}", user.getEmail(), mailEx.getMessage());
                }
            }
            logger.info("[EMAIL DISPATCH] Verification link requested for user id {}", user.getId());
        }

        // 6. Generate an ACCESS JWT only for active accounts (never for pending accounts, BUG-15)
        String token = "active".equalsIgnoreCase(initialStatus)
                ? jwtUtil.generateToken(user.getId(), user.getRole())
                : null;

        // 7. Build and return the response
        UserResponse userResponse = new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getAccountStatus());

        String message = "pending".equals(initialStatus)
                ? "Registration submitted. An email verification link has been sent to your email. Your instructor account is awaiting administrator approval."
                : "Registration successful";

        return new AuthResponse(message, token, userResponse);
    }

    /**
     * Authenticate a user.
     * Throws InvalidCredentialsException on failure.
     * Throws AccountStatusException if account is pending or suspended.
     * FR-I01: Displays 'Awaiting admin approval' message for pending instructors.
     */
    public AuthResponse login(LoginRequest request) {
        // 1. Look up user by email
        User user = userRepository.findByEmail(request.getEmail().toLowerCase().trim())
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        // 2. Compare passwords
        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        // 3. Verify account status
        // ADM-033: Block soft-deleted/anonymized accounts from logging in
        String status = user.getAccountStatus();
        if (user.isDeleted() || "deleted".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException("This account has been deleted");
        } else if ("pending".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException(
                    "Awaiting admin approval: Your instructor account is pending administrator approval");
        } else if ("suspended".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException(
                    "Your account has been suspended. Please contact support");
        } else if ("rejected".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException("Your instructor application was rejected");
        }

        // 4. Generate a JWT token
        String token = jwtUtil.generateToken(user.getId(), user.getRole());

        // 5. Build and return the response
        UserResponse userResponse = new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getAccountStatus());
        return new AuthResponse("Login successful", token, userResponse);
    }

    /**
     * Verifies an email token.
     * FR-I01: Email verification link validation.
     */
    @Transactional
    public ApiResponse verifyEmail(String token) {
        if (token == null || !jwtUtil.validateToken(token) || !"VERIFY_EMAIL".equals(jwtUtil.getPurposeFromToken(token))) {
            throw new InvalidCredentialsException("Invalid or expired verification token");
        }

        Integer userId = jwtUtil.getUserIdFromToken(token);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!user.isEmailVerified()) {
            user.setEmailVerified(true);
            userRepository.save(user);
            if (userCache != null) {
                userCache.invalidate(user.getId());
            }
        }

        String msg = "instructor".equalsIgnoreCase(user.getRole())
                ? "Email verified successfully. Your instructor account is awaiting administrator approval."
                : "Email verified successfully.";
        return new ApiResponse(true, msg);
    }

    /**
     * Get the current user's info from a User entity.
     * Called by the /me endpoint.
     */
    public UserResponse getCurrentUser(User user) {
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getAccountStatus());
    }

    /**
     * Authenticate or auto-register a user via Google Account.
     * Google has already verified the email ownership.
     */
    @Transactional
    public AuthResponse loginOrRegisterWithGoogle(GoogleAuthRequest request) {
        if (googleIdentity == null) throw new InvalidCredentialsException("Google sign-in is unavailable");
        var identity = googleIdentity.verify(request);
        String cleanEmail = identity.email();
        String name = identity.name();

        Optional<User> existingUser = userRepository.findByEmail(cleanEmail);
        User user;
        if (existingUser.isPresent()) {
            user = existingUser.get();
            // ADM-033: Block soft-deleted accounts from Google OAuth login
            if (user.isDeleted() || "deleted".equalsIgnoreCase(user.getAccountStatus())) {
                throw new AccountStatusException("This account has been deleted");
            } else if ("pending".equalsIgnoreCase(user.getAccountStatus())) {
                throw new AccountStatusException("Awaiting admin approval");
            } else if ("suspended".equalsIgnoreCase(user.getAccountStatus())) {
                throw new com.olp.exception.AccountStatusException(
                        "Your account has been suspended. Please contact support");
            } else if ("rejected".equalsIgnoreCase(user.getAccountStatus())) {
                throw new com.olp.exception.AccountStatusException("Your instructor application was rejected");
            }
            if (!"active".equalsIgnoreCase(user.getAccountStatus())) throw new AccountStatusException("Account is inactive");
        } else {
            String requestedRole = (request.getRole() == null || request.getRole().isBlank())
                    ? "student"
                    : request.getRole().toLowerCase(java.util.Locale.ROOT).trim();
            if ("admin".equals(requestedRole) || "sub_admin".equals(requestedRole)) {
                throw new IllegalArgumentException("Cannot self-register as an administrator");
            }
            if (!com.olp.security.UserRoles.SELF_REGISTERABLE.contains(requestedRole)) {
                throw new IllegalArgumentException("Invalid role specified for Google sign-in");
            }

            if ("instructor".equals(requestedRole)) {
                user = new User(
                        name,
                        cleanEmail,
                        passwordEncoder.encode(UUID.randomUUID().toString()),
                        "instructor",
                        "pending");
                user.setEmailVerified(true);
                user = userRepository.save(user);

                String qual = request.getQualification() != null ? request.getQualification().trim() : null;
                String exp = request.getExpertise() != null ? request.getExpertise().trim() : null;
                instructorProfileRepository.save(new InstructorProfile(user, qual, exp, null));

                UserResponse pendingResp = new UserResponse(
                        user.getId(),
                        user.getName(),
                        user.getEmail(),
                        user.getRole(),
                        user.getAccountStatus());
                return new AuthResponse(
                        "Google account connected. Your instructor application is awaiting administrator approval.",
                        null,
                        pendingResp);
            }

            // Auto-provision a new student or parent account verified by Google.
            // Parents are active immediately, like students; only instructors need approval.
            String provisionedRole = com.olp.security.UserRoles.PARENT.equals(requestedRole)
                    ? com.olp.security.UserRoles.PARENT
                    : com.olp.security.UserRoles.STUDENT;
            user = new User(
                    name,
                    cleanEmail,
                    passwordEncoder.encode(UUID.randomUUID().toString()),
                    provisionedRole,
                    "active");
            user.setEmailVerified(true);
            user = userRepository.save(user);
        }

        if (!user.isEmailVerified()) {
            // Until now nobody had shown this mailbox was theirs, so whoever set the password may not be its
            // owner. Google has proved who is: drop that password and end its sessions before letting them in.
            user.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
            user.setEmailVerified(true);
            user = userRepository.save(user);
            tokenBlacklistService.revokeEarlierUserTokens(user.getId());
            if (userCache != null) {
                userCache.invalidate(user.getId());
            }
        }

        String token = jwtUtil.generateToken(user.getId(), user.getRole());
        UserResponse userResponse = new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getAccountStatus());

        return new AuthResponse("Authenticated successfully via Google", token, userResponse);
    }

    /** True when the Google credential is valid and belongs to this account. Never throws for a bad credential. */
    public boolean isGoogleAccountOf(User user, String idToken) {
        if (googleIdentity == null) return false;
        try {
            return googleIdentity.verify(new GoogleAuthRequest(null, null, idToken)).email().equalsIgnoreCase(user.getEmail());
        } catch (InvalidCredentialsException ex) {
            return false;
        }
    }

    /**
     * FR-I02: Request a password reset link sent to the user's email.
     * Generates a single-use JWT reset token with 15-minute expiration.
     */
    public Map<String, String> forgotPassword(ForgotPasswordRequest request) {
        String cleanEmail = request.getEmail().toLowerCase().trim();
        User user = userRepository.findByEmail(cleanEmail)
                .orElseThrow(() -> new ResourceNotFoundException("No account found with this email address"));

        String status = user.getAccountStatus();
        // ADM-033: Block soft-deleted accounts from password reset
        if (user.isDeleted() || "deleted".equalsIgnoreCase(status)) {
            throw new AccountStatusException("This account has been deleted");
        } else if ("suspended".equalsIgnoreCase(status)) {
            throw new AccountStatusException("Your account has been suspended. Please contact support");
        } else if ("rejected".equalsIgnoreCase(status)) {
            throw new AccountStatusException("Your instructor application was rejected");
        }

        // Generate a single-use password reset token with 15-minute TTL
        String resetToken = jwtUtil.generatePasswordResetToken(user.getId(), 15 * 60 * 1000L);
        String resetLink = cleanBaseUrl(publicApiUrl, "http://localhost:8080") + "/api/auth/password-reset/confirm?token=" + resetToken;

        if (emailService != null) {
            emailService.sendPasswordResetLinkEmail(user.getEmail(), user.getName(), resetLink, 15);
        }

        // The link is a credential: it goes to the mailbox only, never into the response or the logs.
        logger.info("[EMAIL DISPATCH] Password reset link requested for user id {}", user.getId());

        return Map.of("message", "Password reset link sent to your registered email address.");
    }

    /**
     * FR-I02: Confirm password reset using single-use token.
     * Enforces single-use token validation, updates password with BCrypt,
     * and invalidates all existing active sessions/tokens for this user.
     */
    @Transactional
    public Map<String, String> resetPasswordWithToken(ResetPasswordTokenRequest request) {
        String token = request.getToken();
        if (token == null || !jwtUtil.validatePasswordResetToken(token)) {
            throw new InvalidCredentialsException("Invalid or expired password reset token");
        }

        if (tokenBlacklistService != null && tokenBlacklistService.isTokenBlacklisted(token)) {
            throw new InvalidCredentialsException("Password reset token has already been used");
        }

        if (request.getConfirmPassword() != null && !request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("New password and confirm password do not match");
        }

        if (request.getNewPassword().length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters");
        }

        Integer userId = jwtUtil.getUserIdFromToken(token);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // Encode password with BCrypt
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        if (userCache != null) {
            userCache.invalidate(user.getId());
        }

        // Mark single-use token as consumed
        if (tokenBlacklistService != null) {
            tokenBlacklistService.blacklistToken(token);
            // Invalidate all existing tokens/sessions for this user
            tokenBlacklistService.revokeAllUserTokens(user.getId());
        }

        logger.info("[Password Reset] Password reset successful for user id {}. Previous sessions invalidated.", user.getId());

        return Map.of("message", "Password has been successfully reset. All previous sessions have been invalidated. Please log in with your new password.");
    }

    /**
     * FR-I02: Logout user, blacklist their current JWT, and clear SecurityContext.
     */
    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            if (tokenBlacklistService != null) {
                tokenBlacklistService.blacklistToken(token);
            }
        }
        SecurityContextHolder.clearContext();
    }

    public void logout(HttpServletRequest request) {
        if (request != null) {
            String authHeader = request.getHeader("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                logout(authHeader.substring(7));
                return;
            }
        }
        SecurityContextHolder.clearContext();
    }
}
