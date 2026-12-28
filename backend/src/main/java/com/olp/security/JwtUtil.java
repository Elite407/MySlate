package com.olp.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

@Component
public class JwtUtil {

    /** {@code purpose} claim of a child learning-session token. */
    public static final String PURPOSE_CHILD_SESSION = "CHILD_SESSION";
    /**
     * Child tokens use a non-numeric subject so that any code path which reads a subject as a user id
     * ({@link #getUserIdFromToken}) fails instead of treating child 5 as user 5.
     */
    static final String CHILD_SUBJECT_PREFIX = "child:";

    /** Claims of a verified child-session token. */
    public record ChildSessionClaims(Integer childProfileId, Integer parentId, String ageBand, Date issuedAt, Date expiresAt) {}

    private static final String SIGN_IN_CLAIM = "sid";

    private final SecretKey signingKey;
    private final long expirationMs;
    private long accessExpirationMs;

    public JwtUtil(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms}") long expirationMs) {
        // The secret string must be at least 256 bits (32 bytes) for HS256
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
        this.accessExpirationMs = expirationMs;
    }

    /** An access token is short-lived: SignInCookie fetches the next one for as long as the sign-in lasts. */
    @Value("${app.jwt.access-expiration-ms:900000}")
    public void setAccessExpirationMs(long accessExpirationMs) {
        this.accessExpirationMs = Math.min(accessExpirationMs, expirationMs);
    }

    /** Create a JWT containing the user's ID and role. This is what the browser gets when someone signs in. */
    public String generateToken(Integer userId, String role) {
        return generateToken(userId, role, null);
    }

    /** The same, tied to one sign-in, so {@link ParentLock} can lock it while a child practises. */
    public String generateToken(Integer userId, String role, UUID signInId) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + ("VERIFY_EMAIL".equals(role) ? expirationMs : accessExpirationMs));

        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("role", role)
                .claim("purpose", "VERIFY_EMAIL".equals(role) ? "VERIFY_EMAIL" : "ACCESS")
                .claim(SIGN_IN_CLAIM, signInId != null ? signInId.toString() : null)
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey)
                .compact();
    }

    /**
     * Validate the token signature and check if it's expired.
     * Returns true only if the token is valid and not expired.
     */
    public boolean validateToken(String token) {
        try {
            Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            // Token is invalid, expired, or tampered with
            return false;
        }
    }

    /**
     * Extract the user ID from a valid token.
     * Call validateToken() first — this method assumes the token is valid.
     */
    public Integer getUserIdFromToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return Integer.parseInt(claims.getSubject());
    }

    /** The sign-in a valid token belongs to, or null for a token that was not issued through the sign-in cookie. */
    public UUID getSignInIdFromToken(String token) {
        String id = Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token).getPayload().get(SIGN_IN_CLAIM, String.class);
        return id == null ? null : UUID.fromString(id);
    }

    /**
     * Extract the role from a valid token.
     */
    public String getRoleFromToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return claims.get("role", String.class);
    }

    /**
     * Issues a short-lived token for a child learning session, minted for an authenticated parent.
     * The token carries no personal data: profile id, parent id and age band only.
     */
    public String generateChildSessionToken(Integer childProfileId, Integer parentId, String ageBand, long ttlMs) {
        Date now = new Date();
        return Jwts.builder()
                .subject(CHILD_SUBJECT_PREFIX + childProfileId)
                .claim("purpose", PURPOSE_CHILD_SESSION)
                .claim("parentId", parentId)
                .claim("ageBand", ageBand)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlMs))
                .signWith(signingKey)
                .compact();
    }

    /** Parses a child-session token; empty if the token is invalid, expired or of another purpose. */
    public Optional<ChildSessionClaims> parseChildSessionToken(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token).getPayload();
            if (!PURPOSE_CHILD_SESSION.equals(claims.get("purpose", String.class))) {
                return Optional.empty();
            }
            String subject = claims.getSubject();
            if (subject == null || !subject.startsWith(CHILD_SUBJECT_PREFIX)) {
                return Optional.empty();
            }
            Integer childId = Integer.valueOf(subject.substring(CHILD_SUBJECT_PREFIX.length()));
            Integer parentId = claims.get("parentId", Integer.class);
            if (parentId == null) {
                return Optional.empty();
            }
            return Optional.of(new ChildSessionClaims(childId, parentId, claims.get("ageBand", String.class),
                    claims.getIssuedAt(), claims.getExpiration()));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Extract the issue date (issuedAt) from a token.
     */
    public Date getIssuedAtFromToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return claims.getIssuedAt();
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Extract purpose claim from token.
     */
    public String getPurposeFromToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return claims.get("purpose", String.class);
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
