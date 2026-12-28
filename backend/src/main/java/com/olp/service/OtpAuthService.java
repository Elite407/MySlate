package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.TwoFactorToken;
import com.olp.entity.User;
import com.olp.exception.*;
import com.olp.repository.TwoFactorTokenRepository;
import com.olp.repository.UserRepository;
import com.olp.security.JwtUtil;
import com.olp.security.UserSecurityIdentityCache;
import jakarta.persistence.EntityManagerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Service for OTP-based Authentication and Password Reset.
 *
 * Provides:
 *  1. Password Reset via Email OTP (Forgot Password flow)
 *  2. Passwordless Login via Email OTP (Alternative authentication flow)
 *  3. Password Change via Current Password (Standard authenticated profile flow)
 */
@Service
public class OtpAuthService {

    private static final Logger log = LoggerFactory.getLogger(OtpAuthService.class);

    private static final int OTP_EXPIRY_MINUTES = 10;
    private static final int MAX_ATTEMPTS = 3;
    private static final int RESEND_SECONDS = 60;
    private static final String NO_ACTIVE_CODE = "That code isn’t right or is no longer valid. Please ask for a new one.";

    private static final String PURPOSE_PASSWORD_RESET = "PASSWORD_RESET";

    private final TwoFactorTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final EmailService emailService;
    @Autowired(required = false)
    private UserSecurityIdentityCache userCache;
    private final TokenBlacklistService tokenBlacklistService;
    private TransactionTemplate transactions;
    private EntityManagerFactory entityManagerFactory;
    private final SecureRandom secureRandom = new SecureRandom();
    private byte[] codeKey = secureRandom.generateSeed(32);

    @Autowired
    public OtpAuthService(TwoFactorTokenRepository tokenRepository,
                          UserRepository userRepository,
                          PasswordEncoder passwordEncoder,
                          JwtUtil jwtUtil,
                          EmailService emailService,
                          TokenBlacklistService tokenBlacklistService) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.emailService = emailService;
        this.tokenBlacklistService = tokenBlacklistService != null ? tokenBlacklistService : new TokenBlacklistService();
    }

    public OtpAuthService(TwoFactorTokenRepository tokenRepository,
                          UserRepository userRepository,
                          PasswordEncoder passwordEncoder,
                          JwtUtil jwtUtil,
                          EmailService emailService) {
        this(tokenRepository, userRepository, passwordEncoder, jwtUtil, emailService, new TokenBlacklistService());
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager manager) {
        this.transactions = new TransactionTemplate(manager);
    }

    @Value("${app.jwt.secret}")
    public void setCodeKey(String secret) {
        this.codeKey = secret.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * With only a million codes, a plain hash could be reversed by trying them all. Without the server's key this one
     * cannot, and it is tied to the account, so equal codes look different.
     */
    String hashOf(User user, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(codeKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("reset-code:" + user.getId() + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Autowired(required = false)
    public void setEntityManagerFactory(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    // =========================================================================
    // 1. PASSWORD RESET VIA EMAIL OTP
    // =========================================================================

    /**
     * Not one transaction on purpose: the code is saved first, then emailed with no database connection held,
     * because the email provider can take seconds to answer.
     */
    public SendOtpResponse sendPasswordResetOtp(String email) {
        String cleanEmail = email.toLowerCase().trim();

        if (!isDomainDeliverable(cleanEmail)) {
            throw new IllegalArgumentException("Email does not exist. The domain is invalid or cannot receive emails.");
        }

        // Checked before looking anyone up, so the answer is the same for every address.
        if (!emailService.canDeliver()) {
            throw new MailDeliveryException("We can’t send emails right now, so we can’t reset your password yet. Please try again later.", false);
        }

        SendOtpResponse receipt = new SendOtpResponse(
                "If your account is eligible, you will receive a reset code valid for " + OTP_EXPIRY_MINUTES + " minutes.",
                maskEmail(cleanEmail));
        ResetCode reset = inTransaction(() -> issueResetCode(cleanEmail));
        if (reset == null) return receipt;

        RequestConnection.release(entityManagerFactory);

        try {
            emailService.sendOtpEmail(cleanEmail, reset.user().getName(), reset.code(), "Password Reset", OTP_EXPIRY_MINUTES);
        } catch (RuntimeException ex) {
            // Nobody received this code. Left active, it would make the parent wait a minute to ask again.
            inTransaction(() -> {
                tokenRepository.invalidateAllForUserAndPurpose(reset.user(), PURPOSE_PASSWORD_RESET);
                return null;
            });
            throw ex;
        }
        logOtpDispatch("PASSWORD RESET OTP", cleanEmail);
        return receipt;
    }

    private record ResetCode(User user, String code) {}

    /** Saves a new code, or returns null when this address should not get one. */
    private ResetCode issueResetCode(String cleanEmail) {
        User user = userRepository.findByEmail(cleanEmail).orElse(null);
        if (user == null || !"active".equalsIgnoreCase(user.getAccountStatus())) return null;

        // One code a minute: the last one still works, and this stops inbox flooding and rapid guessing.
        boolean justSent = tokenRepository.findLatestUnusedByUserAndPurpose(user, PURPOSE_PASSWORD_RESET)
                .filter(t -> t.getCreatedAt().isAfter(LocalDateTime.now().minusSeconds(RESEND_SECONDS)))
                .isPresent();
        if (justSent) return null;

        // Invalidate previous unused password reset tokens
        tokenRepository.invalidateAllForUserAndPurpose(user, PURPOSE_PASSWORD_RESET);

        String otpCode = String.format("%06d", secureRandom.nextInt(1_000_000));
        LocalDateTime now = LocalDateTime.now();
        tokenRepository.save(new TwoFactorToken(user, hashOf(user, otpCode), now, now.plusMinutes(OTP_EXPIRY_MINUTES), PURPOSE_PASSWORD_RESET));
        return new ResetCode(user, otpCode);
    }

    private <T> T inTransaction(Supplier<T> work) {
        return transactions == null ? work.get() : transactions.execute(status -> work.get());
    }

    @Transactional(noRollbackFor = {OtpInvalidException.class, OtpExpiredException.class})
    public void resetPasswordWithOtp(ResetPasswordWithOtpRequest request) {
        String cleanEmail = request.getEmail().toLowerCase().trim();
        User user = userRepository.findByEmail(cleanEmail)
                .orElseThrow(() -> new OtpInvalidException(NO_ACTIVE_CODE));

        verifyOtpAndResetPassword(user, request.getOtpCode(), request.getNewPassword(), request.getConfirmPassword(), PURPOSE_PASSWORD_RESET);
    }

    private void verifyOtpAndResetPassword(User user, String otpCode, String newPassword, String confirmPassword, String purpose) {
        validateAccountStatus(user);

        if (!newPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException("New password and confirmation password do not match.");
        }

        consumeCode(user, purpose, otpCode);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setEmailVerified(true); // The code only ever went to this inbox.
        userRepository.save(user);
        if (userCache != null) userCache.invalidate(user.getId());

        if (tokenBlacklistService != null) {
            // Not revokeAllUserTokens: that would also reject someone who signs in again straight away.
            tokenBlacklistService.revokeEarlierUserTokens(user.getId());
        }

        log.info("[OTP Auth] Password reset completed for account {}", user.getId());
    }

    private void consumeCode(User user, String purpose, String otpCode) {
        TwoFactorToken token = tokenRepository.findLatestUnusedByUserAndPurpose(user, purpose)
                .orElseThrow(() -> new OtpInvalidException(NO_ACTIVE_CODE));

        if (token.getAttemptCount() >= MAX_ATTEMPTS) {
            throw new TooManyOtpAttemptsException("That’s too many tries. Please ask for a new code in a minute.");
        }

        if (token.isExpired()) {
            token.setUsed(true);
            tokenRepository.save(token);
            throw new OtpExpiredException("That code has expired. Please ask for a new one.");
        }

        token.incrementAttempt();
        if (!MessageDigest.isEqual(token.getOtpCode().getBytes(StandardCharsets.UTF_8),
                hashOf(user, otpCode.trim()).getBytes(StandardCharsets.UTF_8))) {
            tokenRepository.save(token);
            int remaining = MAX_ATTEMPTS - token.getAttemptCount();
            throw new OtpInvalidException("That code isn’t right. " + (remaining == 1 ? "1 try left." : remaining + " tries left."));
        }

        token.setUsed(true);
        tokenRepository.save(token);

    }

    private void validateAccountStatus(User user) {
        String status = user.getAccountStatus();
        if ("pending".equalsIgnoreCase(status)) {
            throw new AccountStatusException("This account is not active yet");
        } else if ("suspended".equalsIgnoreCase(status)) {
            throw new AccountStatusException("Your account has been suspended. Please contact support");
        } else if ("rejected".equalsIgnoreCase(status)) {
            throw new AccountStatusException("This account is not active");
        }
    }

    private void logOtpDispatch(String title, String email) {
        // OTP values are authentication secrets and must never be written to logs.
        // Mask the recipient as well so operational logs retain useful context
        // without exposing the full account identifier.
        log.info("[OTP Auth] {} dispatched to {} (expires in {} minutes)",
                title, maskEmail(email), OTP_EXPIRY_MINUTES);
    }

    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        String[] parts = email.split("@", 2);
        String local = parts[0];
        String domain = parts[1];
        if (local.length() <= 2) {
            return local.charAt(0) + "***@" + domain;
        }
        return local.substring(0, 2) + "***@" + domain;
    }

    private boolean isDomainDeliverable(String email) {
        if (email == null || !email.contains("@")) {
            return false;
        }
        String domain = email.substring(email.indexOf('@') + 1).trim().toLowerCase();
        if (domain.isBlank() || !domain.contains(".")) {
            return false;
        }

        // Recognized domains and test environments
        if (domain.equals("gmail.com") ||
            domain.equals("yahoo.com") ||
            domain.equals("outlook.com") ||
            domain.equals("hotmail.com") ||
            domain.equals("icloud.com") ||
            domain.equals("dau.ac.in") ||
            domain.equals("example.com") ||
            domain.equals("random.com") ||
            domain.equals("myslate.com") ||
            domain.equals("test.com")) {
            return true;
        }

        try {
            java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("com.sun.jndi.dns.timeout.initial", "2000");
            env.put("com.sun.jndi.dns.timeout.retries", "1");
            javax.naming.directory.DirContext ictx = new javax.naming.directory.InitialDirContext(env);
            javax.naming.directory.Attributes attrs = ictx.getAttributes(domain, new String[]{"MX"});
            javax.naming.directory.Attribute attr = attrs.get("MX");
            if (attr != null && attr.size() > 0) {
                return true;
            }
            attrs = ictx.getAttributes(domain, new String[]{"A"});
            javax.naming.directory.Attribute aAttr = attrs.get("A");
            return aAttr != null && aAttr.size() > 0;
        } catch (Exception e) {
            log.warn("[OTP Auth] DNS MX lookup failed for domain {}: {}", domain, e.getMessage());
            return false;
        }
    }
}
