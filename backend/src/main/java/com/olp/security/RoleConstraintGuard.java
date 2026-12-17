package com.olp.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Fails startup when the {@code users.role} CHECK constraint rejects a role the application can write.
 *
 * <p>{@code spring.jpa.hibernate.ddl-auto=validate} checks tables and columns but not CHECK constraints.
 * Before V19 the code could create {@code parent} users while the database forbade them, so the app booted
 * cleanly and the first parent sign-up failed at INSERT with a 500. This guard turns that class of drift
 * into a boot failure.</p>
 *
 * <p>Only PostgreSQL exposes {@code pg_constraint}; on any other database the check is skipped with a warning.</p>
 */
@Component
public class RoleConstraintGuard implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RoleConstraintGuard.class);

    static final String CONSTRAINT_SQL =
            "SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c "
                    + "JOIN pg_class t ON t.oid = c.conrelid "
                    + "WHERE t.relname = 'users' AND c.conname = 'chk_users_role'";

    private final JdbcTemplate jdbcTemplate;
    private final boolean enabled;

    public RoleConstraintGuard(JdbcTemplate jdbcTemplate,
                               @Value("${app.schema.role-guard.enabled:true}") boolean enabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        List<String> definitions;
        try {
            definitions = jdbcTemplate.queryForList(CONSTRAINT_SQL, String.class);
        } catch (DataAccessException ex) {
            log.warn("Skipping users.role constraint check (not PostgreSQL or catalog unavailable): {}", ex.getMessage());
            return;
        }
        if (definitions.isEmpty()) {
            log.warn("No chk_users_role constraint found on users; role values are unconstrained in the database.");
            return;
        }
        Set<String> missing = missingRoles(definitions.get(0), UserRoles.ALL);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("users.role CHECK constraint does not permit roles " + missing
                    + " that the application writes. Apply the latest Flyway migration (V19+). Constraint: "
                    + definitions.get(0));
        }
        log.info("users.role CHECK constraint permits all application roles {}", new TreeSet<>(UserRoles.ALL));
    }

    /** Roles from {@code required} that do not appear as a quoted literal in the constraint definition. */
    static Set<String> missingRoles(String constraintDefinition, Set<String> required) {
        Set<String> missing = new TreeSet<>();
        String def = constraintDefinition == null ? "" : constraintDefinition;
        for (String role : required) {
            if (!def.contains("'" + role + "'")) {
                missing.add(role);
            }
        }
        return missing;
    }
}
