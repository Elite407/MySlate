package com.olp.service;

import com.olp.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Parental consent, required before a child profile or learning session exists.
 *
 * <p>The parent agrees in the app, then confirms from a link sent to their email, and receives a receipt.
 * Without email delivery the request fails rather than silently skipping confirmation; local development
 * can opt out with {@code CONSENT_EMAIL_CONFIRMATION=false}.</p>
 */
@Service
public class ParentalConsentService {

    /** Change this only when the policy changes in a way that needs fresh consent. */
    public static final String POLICY_VERSION = "2026-12-25";

    public record ConsentStatus(String status, String policyVersion, boolean emailConfirmationRequired,
                                LocalDateTime grantedAt) {}

    private final JdbcTemplate jdbc;
    private final EmailService email;
    private final boolean emailConfirmation;
    private final String frontendUrl;
    private final SecureRandom random = new SecureRandom();

    public ParentalConsentService(JdbcTemplate jdbc, EmailService email,
                                  @Value("${app.consent.email-confirmation:${CONSENT_EMAIL_CONFIRMATION:true}}") boolean emailConfirmation,
                                  @Value("${app.frontend-url:${FRONTEND_URL:http://localhost:3000}}") String frontendUrl) {
        this.jdbc = jdbc;
        this.email = email;
        this.emailConfirmation = emailConfirmation;
        this.frontendUrl = frontendUrl == null || frontendUrl.isBlank()
                ? "http://localhost:3000" : frontendUrl.trim().replaceAll("/+$", "");
    }

    @Transactional(readOnly = true)
    public ConsentStatus status(User parent) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT status, granted_at FROM parental_consents WHERE parent_id = ? AND policy_version = ? "
                        + "AND (status = 'GRANTED' OR (status = 'PENDING' AND token_expires_at > NOW()))",
                parent.getId(), POLICY_VERSION);
        if (rows.isEmpty()) {
            return new ConsentStatus("NONE", POLICY_VERSION, emailConfirmation, null);
        }
        java.sql.Timestamp granted = (java.sql.Timestamp) rows.get(0).get("granted_at");
        return new ConsentStatus((String) rows.get(0).get("status"), POLICY_VERSION, emailConfirmation,
                granted == null ? null : granted.toLocalDateTime());
    }

    @Transactional(readOnly = true)
    public void requireGranted(User parent) {
        if (!"GRANTED".equals(status(parent).status())) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED,
                    "Please review and confirm parental consent first.");
        }
    }

    @Transactional
    public ConsentStatus request(User parent, boolean accepted, String policyVersion) {
        if (!accepted || !POLICY_VERSION.equals(policyVersion)) {
            throw new IllegalArgumentException("Please read and accept the current privacy policy.");
        }
        if ("GRANTED".equals(status(parent).status())) {
            return status(parent);
        }
        if (!emailConfirmation) {
            clearPending(parent);
            jdbc.update("INSERT INTO parental_consents (parent_id, policy_version, method, status, granted_at) "
                    + "VALUES (?, ?, 'IN_APP', 'GRANTED', NOW())", parent.getId(), POLICY_VERSION);
            return status(parent);
        }
        if (!email.canDeliver()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "We can’t send the confirmation email right now. Please try again later.");
        }
        Integer recent = jdbc.queryForObject("SELECT COUNT(*) FROM parental_consents WHERE parent_id = ? "
                + "AND status = 'PENDING' AND requested_at > NOW() - INTERVAL '60 seconds'", Integer.class, parent.getId());
        if (recent != null && recent > 0) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "We just sent you an email. Please wait a minute before asking for another.");
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        clearPending(parent);
        jdbc.update("INSERT INTO parental_consents (parent_id, policy_version, method, status, token_hash, token_expires_at) "
                + "VALUES (?, ?, 'EMAIL_CONFIRMED', 'PENDING', ?, NOW() + INTERVAL '48 hours')",
                parent.getId(), POLICY_VERSION, sha256(token));
        // A delivery failure rolls the request back, so the parent can simply try again.
        email.sendParentEmail(parent.getEmail(), parent.getName(), "Please confirm consent for your child to use MySlate",
                "One last step",
                List.of("You asked to set up MySlate for your child. Please confirm that you are their parent or legal guardian "
                                + "and agree to our privacy policy.",
                        "The link works for 48 hours. If this wasn’t you, ignore this email and nothing will be set up."),
                "Review and confirm", frontendUrl + "/consent/confirm?token=" + token);
        return status(parent);
    }

    /** Public: whoever holds the emailed token confirms. Single use. */
    @Transactional
    public void confirm(String token) {
        List<Map<String, Object>> parents = token == null || token.isBlank() || token.length() > 100 ? List.of()
                : jdbc.queryForList("UPDATE parental_consents c SET status = 'GRANTED', granted_at = NOW(), token_hash = NULL "
                        + "FROM users u WHERE u.id = c.parent_id AND c.token_hash = ? AND c.status = 'PENDING' "
                        + "AND c.token_expires_at > NOW() RETURNING u.email, u.name", sha256(token));
        if (parents.isEmpty()) {
            throw new IllegalArgumentException("This link has expired or was already used. Sign in to ask for a new one.");
        }
        email.trySendParentEmail((String) parents.get(0).get("email"), (String) parents.get(0).get("name"),
                "Your MySlate consent is confirmed", "Thank you, you’re all set",
                List.of("You confirmed consent for your children to use MySlate.",
                        "You can download or delete their information, or withdraw consent, at any time under Privacy in your dashboard.",
                        "If you did not do this, open your dashboard and withdraw consent straight away."),
                "Open my dashboard", frontendUrl + "/parent");
    }

    @Transactional
    public void withdraw(User parent) {
        jdbc.update("UPDATE parental_consents SET status = 'WITHDRAWN', withdrawn_at = NOW(), token_hash = NULL "
                + "WHERE parent_id = ? AND status IN ('PENDING', 'GRANTED')", parent.getId());
    }

    private void clearPending(User parent) {
        jdbc.update("DELETE FROM parental_consents WHERE parent_id = ? AND status = 'PENDING'", parent.getId());
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
