package com.olp.security;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoleConstraintGuardTest {

    /** Exactly what pg_get_constraintdef returns for the V9 constraint (before V19). */
    private static final String V9_DEF =
            "CHECK (((role)::text = ANY ((ARRAY['student'::character varying, 'instructor'::character varying, "
                    + "'admin'::character varying, 'sub_admin'::character varying])::text[])))";

    private static final String V19_DEF =
            "CHECK (((role)::text = ANY ((ARRAY['student'::character varying, 'instructor'::character varying, "
                    + "'admin'::character varying, 'sub_admin'::character varying, 'parent'::character varying])::text[])))";

    private static RoleConstraintGuard guardReturning(List<String> rows) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class))).thenReturn(rows);
        return new RoleConstraintGuard(jdbc, true);
    }

    @Test
    void preV19ConstraintIsDetectedAsMissingParent() {
        assertEquals(Set.of("parent"), RoleConstraintGuard.missingRoles(V9_DEF, UserRoles.ALL));
    }

    @Test
    void failsStartupWhenDatabaseRejectsAnApplicationRole() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guardReturning(List.of(V9_DEF)).run(null));
        assertTrue(ex.getMessage().contains("[parent]"), ex.getMessage());
    }

    @Test
    void passesOnceV19IsApplied() {
        assertDoesNotThrow(() -> guardReturning(List.of(V19_DEF)).run(null));
    }

    @Test
    void doesNotMatchARoleThatIsOnlyASubstringOfAnother() {
        // 'admin' appears inside 'sub_admin'; only the quoted literal counts.
        String onlySubAdmin = "CHECK (((role)::text = ANY ((ARRAY['student'::character varying, "
                + "'instructor'::character varying, 'sub_admin'::character varying, 'parent'::character varying])::text[])))";
        assertEquals(Set.of("admin"), RoleConstraintGuard.missingRoles(onlySubAdmin, UserRoles.ALL));
    }

    @Test
    void skipsWhenCatalogIsUnavailable() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class)))
                .thenThrow(new DataAccessResourceFailureException("pg_constraint not found (H2)"));
        assertDoesNotThrow(() -> new RoleConstraintGuard(jdbc, true).run(null));
    }

    @Test
    void skipsWhenNoConstraintExists() {
        assertDoesNotThrow(() -> guardReturning(List.of()).run(null));
    }

    @Test
    void canBeDisabled() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        assertDoesNotThrow(() -> new RoleConstraintGuard(jdbc, false).run(null));
        verifyNoInteractions(jdbc);
    }

    @Test
    void parentIsSelfRegisterableButAdminsAreNot() {
        assertTrue(UserRoles.SELF_REGISTERABLE.contains(UserRoles.PARENT));
        assertFalse(UserRoles.SELF_REGISTERABLE.contains(UserRoles.ADMIN));
        assertFalse(UserRoles.SELF_REGISTERABLE.contains(UserRoles.SUB_ADMIN));
        assertTrue(UserRoles.ALL.containsAll(UserRoles.SELF_REGISTERABLE));
    }
}
