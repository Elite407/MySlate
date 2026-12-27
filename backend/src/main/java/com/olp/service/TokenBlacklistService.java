package com.olp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Service for tracking blacklisted JWT tokens (e.g., on logout or single-use consumption)
 * and revoking all active sessions for a user (e.g., following a password reset).
 *
 * <p>The database holds them, so they outlast a restart. Every request asks, so the answer comes from a copy in
 * memory. This server's own changes show there at once; another server's within {@link #REFRESH_AFTER}.</p>
 */
@Service
public class TokenBlacklistService {

    private static final Logger log = LoggerFactory.getLogger(TokenBlacklistService.class);
    private static final Duration REFRESH_AFTER = Duration.ofSeconds(15);

    /** Ended tokens, by hash, with the time after which they no longer need remembering. */
    private final Map<String, Instant> blacklistedTokens = new ConcurrentHashMap<>();

    /** Users whose sessions from before a moment are all invalid. */
    private final Map<Integer, Cutoff> userRevocationMap = new ConcurrentHashMap<>();

    private record Cutoff(Instant endedBefore, Instant expiresAt) {}

    private final ReentrantLock refreshing = new ReentrantLock();
    private volatile Instant refreshedAt;
    private JdbcTemplate jdbc;
    private Duration keepFor = Duration.ofDays(1);

    @Autowired(required = false)
    public void setJdbcTemplate(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** No sign-in lasts longer than this, so nothing needs remembering for longer. */
    @Value("${app.jwt.expiration-ms:86400000}")
    public void setLongestSession(long millis) {
        keepFor = Duration.ofMillis(millis).plusMinutes(5);
    }

    /**
     * Blacklist an individual token so it can no longer be used.
     */
    public void blacklistToken(String token) {
        if (token == null || token.isBlank()) return;
        String hash = hash(token);
        Instant expiresAt = Instant.now().plus(keepFor);
        blacklistedTokens.put(hash, expiresAt);
        if (jdbc == null) return;
        jdbc.update("DELETE FROM ended_sessions WHERE expires_at < NOW()");
        jdbc.update("INSERT INTO ended_sessions (token_hash, expires_at) VALUES (?, ?) ON CONFLICT (token_hash) DO NOTHING",
                hash, Timestamp.from(expiresAt));
    }

    /**
     * Check if a specific token has been blacklisted.
     */
    public boolean isTokenBlacklisted(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        refreshIfOld();
        return blacklistedTokens.containsKey(hash(token));
    }

    /**
     * Revoke all active sessions for a user (called after password reset).
     */
    public void revokeAllUserTokens(Integer userId) {
        if (userId != null) {
            endSessionsBefore(userId, Instant.now());
        }
    }

    /** Ends every earlier session while keeping one that is about to be issued in this same request. */
    public void revokeEarlierUserTokens(Integer userId) {
        // Token issue times have whole-second precision and isUserTokenRevoked allows one second of slack.
        endSessionsBefore(userId, Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(1));
    }

    private void endSessionsBefore(Integer userId, Instant moment) {
        Cutoff cutoff = new Cutoff(moment, moment.plus(keepFor));
        userRevocationMap.put(userId, cutoff);
        if (jdbc == null) return;
        jdbc.update("DELETE FROM sign_in_sessions WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM session_cutoffs WHERE expires_at < NOW()");
        jdbc.update("INSERT INTO session_cutoffs (user_id, ended_before, expires_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT (user_id) DO UPDATE SET ended_before = EXCLUDED.ended_before, expires_at = EXCLUDED.expires_at",
                userId, Timestamp.from(cutoff.endedBefore()), Timestamp.from(cutoff.expiresAt()));
    }

    /**
     * Check if a token for the user was issued prior to a password reset / session revocation.
     */
    public boolean isUserTokenRevoked(Integer userId, Date issuedAt) {
        if (userId == null) {
            return false;
        }
        refreshIfOld();
        Cutoff cutoff = userRevocationMap.get(userId);
        if (cutoff == null) {
            return false;
        }
        if (issuedAt == null) {
            return true;
        }
        // If the token was issued before the revocation timestamp, it is invalid
        return issuedAt.toInstant().isBefore(cutoff.endedBefore().plusSeconds(1));
    }

    private void refreshIfOld() {
        if (jdbc == null || !isOld()) return;
        // The first request after a start waits for the list. Later ones use what is known while one of them reloads it.
        if (refreshedAt == null) refreshing.lock();
        else if (!refreshing.tryLock()) return;
        try {
            if (!isOld()) return;
            Instant now = Instant.now();
            jdbc.query("SELECT token_hash, expires_at FROM ended_sessions WHERE expires_at >= NOW()",
                    rs -> { blacklistedTokens.put(rs.getString(1), rs.getTimestamp(2).toInstant()); });
            jdbc.query("SELECT user_id, ended_before, expires_at FROM session_cutoffs WHERE expires_at >= NOW()", rs -> {
                // The later one wins: this server may have ended sessions in a transaction that is still open.
                userRevocationMap.merge(rs.getInt(1), new Cutoff(rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant()),
                        (known, stored) -> stored.endedBefore().isAfter(known.endedBefore()) ? stored : known);
            });
            blacklistedTokens.values().removeIf(now::isAfter);
            userRevocationMap.values().removeIf(cutoff -> now.isAfter(cutoff.expiresAt()));
            refreshedAt = now;
        } catch (DataAccessException ex) {
            log.warn("Could not reload ended sessions; using the ones already known: {}", ex.getMessage());
        } finally {
            refreshing.unlock();
        }
    }

    private boolean isOld() {
        return refreshedAt == null || refreshedAt.plus(REFRESH_AFTER).isBefore(Instant.now());
    }

    /** The token itself is never stored: anyone who could read the table could use it. */
    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.trim().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Clear all records (useful for testing).
     */
    public void clear() {
        blacklistedTokens.clear();
        userRevocationMap.clear();
    }
}
