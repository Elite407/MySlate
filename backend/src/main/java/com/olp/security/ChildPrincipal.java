package com.olp.security;

/**
 * Authenticated principal for a child learning session ({@code ROLE_child}).
 * Carries no personal data: only the profile id, the owning parent's id and the age band.
 * Child principals are confined to {@code /api/slate/**} by {@link JwtAuthenticationFilter}
 * and {@link SecurityConfig}.
 */
public record ChildPrincipal(Integer childProfileId, Integer parentId, String ageBand) {

    /** Spring authority role name (granted as {@code ROLE_child}). Not a {@code users.role} value. */
    public static final String ROLE = "child";
}
