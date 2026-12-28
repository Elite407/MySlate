package com.olp.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Keeps a child who is practising out of the parent area. The lock belongs to the sign-in, on the server: a new tab
 * uses the same sign-in, so it is locked too. {@link JwtAuthenticationFilter} enforces it, and the grown-up check
 * takes it off.
 */
@Component
public class ParentLock {

    /** All a locked sign-in may do: pass the grown-up check, or sign out and in again. */
    private static final String GROWN_UP_CHECK = "/api/parent/verify-exit";
    private static final String SIGN_IN_PATHS = "/api/auth/";

    public enum State { OPEN, LOCKED, ENDED }

    /** Which sign-in a request belongs to, kept as the authentication's details. */
    record SignInId(UUID id) {}

    private final JdbcTemplate jdbc;

    public ParentLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    State stateOf(SignInId signIn) {
        List<Boolean> locked = jdbc.queryForList("SELECT parent_locked FROM sign_in_sessions WHERE id = ?", Boolean.class, signIn.id());
        if (locked.isEmpty()) return State.ENDED;
        return Boolean.TRUE.equals(locked.get(0)) ? State.LOCKED : State.OPEN;
    }

    /** An allow list, so an address written in an unusual way is refused rather than let through. */
    static boolean allowedWhileLocked(String path) {
        return path.equals(GROWN_UP_CHECK) || path.startsWith(SIGN_IN_PATHS);
    }

    public void lock() {
        set(true);
    }

    public void unlock() {
        set(false);
    }

    private void set(boolean locked) {
        Authentication who = SecurityContextHolder.getContext().getAuthentication();
        if (who != null && who.getDetails() instanceof SignInId signIn) {
            jdbc.update("UPDATE sign_in_sessions SET parent_locked = ? WHERE id = ?", locked, signIn.id());
        }
    }
}
