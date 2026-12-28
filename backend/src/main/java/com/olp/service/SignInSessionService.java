package com.olp.service;

import com.olp.entity.User;
import com.olp.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Keeps someone signed in without a long-lived token in the page. The browser holds one secret in a cookie that
 * scripts cannot read, and swaps it for a short access token. Each swap also replaces the secret, so a stolen copy
 * stops working, and using an old secret ends the whole sign-in.
 */
@Service
public class SignInSessionService {

    private static final Logger log = LoggerFactory.getLogger(SignInSessionService.class);

    /** Two tabs may renew together, or a reply may be lost, so the secret just replaced still works briefly. */
    private static final Duration GRACE = Duration.ofMinutes(2);

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final byte[] key;
    private final Duration lifetime;
    private final SecureRandom random = new SecureRandom();

    /** What to put in the cookie, and who it belongs to. */
    public record SignIn(User user, String cookie, Instant expiresAt, boolean keepSignedIn) {
        public UUID id() { return idOf(cookie); }
    }

    public SignInSessionService(JdbcTemplate jdbc, UserRepository users, @Value("${app.jwt.secret}") String key,
                                @Value("${app.jwt.expiration-ms}") long lifetimeMs) {
        this.jdbc = jdbc;
        this.users = users;
        this.key = key.getBytes(StandardCharsets.UTF_8);
        this.lifetime = Duration.ofMillis(lifetimeMs);
    }

    @Transactional
    public SignIn start(Integer userId, boolean keepSignedIn) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UUID id = UUID.randomUUID();
        Instant expiresAt = Instant.now().plus(lifetime);
        jdbc.update("DELETE FROM sign_in_sessions WHERE expires_at < NOW()");
        jdbc.update("INSERT INTO sign_in_sessions (id, user_id, secret_hash, expires_at, keep_signed_in) VALUES (?, ?, ?, ?, ?)",
                id, userId, hash(secret), Timestamp.from(expiresAt), keepSignedIn);
        return new SignIn(null, id + "." + secret, expiresAt, keepSignedIn);
    }

    /** Swaps the cookie's secret for the next one. Empty when the sign-in is over and the cookie should go. */
    @Transactional
    public Optional<SignIn> renew(String cookie) {
        UUID id = idOf(cookie);
        if (id == null) return Optional.empty();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT user_id, secret_hash, previous_hash, renewed_at, expires_at, keep_signed_in FROM sign_in_sessions "
                        + "WHERE id = ? AND expires_at > NOW() FOR UPDATE", id);
        if (rows.isEmpty()) return Optional.empty();
        Map<String, Object> row = rows.get(0);

        String secret = cookie.substring(cookie.indexOf('.') + 1);
        String hash = hash(secret);
        String next = next(id, secret);
        if (hash.equals(row.get("secret_hash"))) {
            jdbc.update("UPDATE sign_in_sessions SET previous_hash = secret_hash, secret_hash = ?, renewed_at = ? WHERE id = ?",
                    hash(next), Timestamp.from(Instant.now()), id);
        } else if (!hash.equals(row.get("previous_hash"))
                || ((Timestamp) row.get("renewed_at")).toInstant().plus(GRACE).isBefore(Instant.now())) {
            end(cookie);
            log.warn("An old sign-in cookie for user {} was used again, so that sign-in was ended", row.get("user_id"));
            return Optional.empty();
        }

        User user = users.findById((Integer) row.get("user_id")).orElse(null);
        if (user == null || user.isDeleted() || !"active".equalsIgnoreCase(user.getAccountStatus())) {
            end(cookie);
            return Optional.empty();
        }
        return Optional.of(new SignIn(user, id + "." + next, ((Timestamp) row.get("expires_at")).toInstant(),
                (Boolean) row.get("keep_signed_in")));
    }

    public void end(String cookie) {
        UUID id = idOf(cookie);
        if (id != null) jdbc.update("DELETE FROM sign_in_sessions WHERE id = ?", id);
    }

    /**
     * The next secret follows from the current one and the server's key, so repeating a request gives the same
     * answer. Someone holding a secret still cannot work out the next.
     */
    private String next(UUID id, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(("sign-in-session:" + id + ":" + secret).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UUID idOf(String cookie) {
        if (cookie == null || cookie.length() > 200 || cookie.indexOf('.') < 0) return null;
        try {
            return UUID.fromString(cookie.substring(0, cookie.indexOf('.')));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
