package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.User;
import com.olp.exception.AccountStatusException;
import com.olp.exception.DuplicateEmailException;
import com.olp.exception.InvalidCredentialsException;
import com.olp.exception.ResourceNotFoundException;
import com.olp.exception.TooManyOtpAttemptsException;
import com.olp.repository.UserRepository;
import com.olp.security.AttemptLimiter;
import com.olp.security.JwtUtil;
import com.olp.security.UserRoles;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {
    @Autowired
    private GoogleLoginIdentity googleIdentity;

    private static final Logger logger = LoggerFactory.getLogger(AuthService.class);

    /** Wrong passwords for one account, whichever address they come from. */
    private static final AttemptLimiter.Rule PER_ACCOUNT = new AttemptLimiter.Rule("olp:auth:account:", 10, 600_000L);

    private AttemptLimiter attempts;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final TokenBlacklistService tokenBlacklistService;
    private final EmailService emailService;
    @Autowired(required = false)
    private com.olp.security.UserSecurityIdentityCache userCache;

    @Value("${app.frontend-url:${FRONTEND_URL:http://localhost:3000}}")
    private String frontendUrl = "http://localhost:3000";

    @Autowired
    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil,
            TokenBlacklistService tokenBlacklistService,
            EmailService emailService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.tokenBlacklistService = tokenBlacklistService != null ? tokenBlacklistService : new TokenBlacklistService();
        this.emailService = emailService;
    }

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil) {
        this(userRepository, passwordEncoder, jwtUtil, new TokenBlacklistService(), null);
    }

    @Autowired(required = false)
    public void setAttemptLimiter(AttemptLimiter attempts) {
        this.attempts = attempts;
    }

    /** The address itself never goes to Redis. */
    private static String accountKey(String email) {
        return DigestUtils.md5DigestAsHex(email.getBytes(StandardCharsets.UTF_8));
    }

    public void setFrontendUrl(String frontendUrl) {
        this.frontendUrl = frontendUrl;
    }

    /**
     * Register a new user.
     * Throws DuplicateEmailException if the email already exists.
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

        if (!UserRoles.SELF_REGISTERABLE.contains(role)) {
            throw new IllegalArgumentException("MySlate accounts are for parents");
        }

        // 3. Hash the password
        String hashedPassword = passwordEncoder.encode(request.getPassword());

        // 4. Create and save the user
        User user = new User(
                request.getName().trim(),
                cleanEmail,
                hashedPassword,
                role,
                "active");
        String normalizedPhone = SmsService.normalizePhoneNumber(request.getPhoneNumber());
        if (normalizedPhone != null) {
            if (userRepository.existsByPhoneNumber(normalizedPhone)) {
                throw new IllegalArgumentException("An account with this mobile number already exists");
            }
            user.setPhoneNumber(normalizedPhone);
        }
        user = userRepository.save(user);

        String token = jwtUtil.generateToken(user.getId(), user.getRole());

        // 7. Build and return the response
        UserResponse userResponse = new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getAccountStatus());

        return new AuthResponse("Registration successful", token, userResponse);
    }

    /**
     * Authenticate a user.
     * Throws InvalidCredentialsException on failure.
     * Throws AccountStatusException if account is pending or suspended.
     */
    public AuthResponse login(LoginRequest request) {
        String cleanEmail = request.getEmail().toLowerCase().trim();
        // Counted for unknown addresses too, so the limit never reveals who has an account.
        String account = accountKey(cleanEmail);
        if (attempts != null && !attempts.allow(PER_ACCOUNT, account)) {
            throw new TooManyOtpAttemptsException("That’s too many tries for this account. Please wait ten minutes, or sign in with Google.");
        }

        // 1. Look up user by email
        User user = userRepository.findByEmail(cleanEmail)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        // 2. Compare passwords
        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        if (attempts != null) attempts.reset(PER_ACCOUNT, account);

        // 3. Verify account status
        // ADM-033: Block soft-deleted/anonymized accounts from logging in
        String status = user.getAccountStatus();
        if (user.isDeleted() || "deleted".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException("This account has been deleted");
        } else if ("pending".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException(
                    "This account is not active yet");
        } else if ("suspended".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException(
                    "Your account has been suspended. Please contact support");
        } else if ("rejected".equalsIgnoreCase(status)) {
            throw new com.olp.exception.AccountStatusException("This account is not active");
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

        return new ApiResponse(true, "Email verified successfully.");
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
                throw new AccountStatusException("This account is not active yet");
            } else if ("suspended".equalsIgnoreCase(user.getAccountStatus())) {
                throw new com.olp.exception.AccountStatusException(
                        "Your account has been suspended. Please contact support");
            } else if ("rejected".equalsIgnoreCase(user.getAccountStatus())) {
                throw new com.olp.exception.AccountStatusException("This account is not active");
            }
            if (!"active".equalsIgnoreCase(user.getAccountStatus())) throw new AccountStatusException("Account is inactive");
        } else {
            user = new User(
                    name,
                    cleanEmail,
                    passwordEncoder.encode(UUID.randomUUID().toString()),
                    UserRoles.PARENT,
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
