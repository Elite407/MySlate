package com.olp.security;

import java.util.Set;

/**
 * Canonical values for {@code users.role}. These must stay in step with the
 * {@code chk_users_role} CHECK constraint, which {@link RoleConstraintGuard} verifies at startup:
 * {@code ddl-auto=validate} does not inspect CHECK constraints, so a role the code can write but
 * the database rejects would otherwise only surface as a 500 on the first INSERT.
 */
public final class UserRoles {

    public static final String STUDENT = "student";
    public static final String INSTRUCTOR = "instructor";
    public static final String ADMIN = "admin";
    public static final String SUB_ADMIN = "sub_admin";
    /** The paying adult who owns zero-PII child profiles. */
    public static final String PARENT = "parent";

    /** Every role the database accepts. STUDENT and INSTRUCTOR are retired: nothing creates them any more. */
    public static final Set<String> ALL = Set.of(STUDENT, INSTRUCTOR, ADMIN, SUB_ADMIN, PARENT);

    /** Roles a person may choose for themselves at sign-up (email or Google). */
    public static final Set<String> SELF_REGISTERABLE = Set.of(PARENT);

    private UserRoles() {}
}
