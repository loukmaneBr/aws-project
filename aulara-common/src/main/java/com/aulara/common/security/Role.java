package com.aulara.common.security;

/**
 * The seven actor roles (BUILD_PLAN_V3 Phase 05), used for authorization from the trusted
 * {@code X-User-Role} header. {@code OWNER} and {@code ORG_ADMIN} are the two admin-level roles
 * (owner is the superset — only the owner touches billing/plan, admin management, org deletion);
 * {@code BRANCH_MANAGER} and {@code STAFF} are operational staff. The former single {@code ADMIN}
 * role maps to {@code ORG_ADMIN}.
 */
public enum Role {
    OWNER,
    ORG_ADMIN,
    BRANCH_MANAGER,
    STAFF,
    TEACHER,
    PARENT,
    STUDENT;

    /** The admin-level roles that may perform organization administration. */
    public boolean isAdminLevel() {
        return this == OWNER || this == ORG_ADMIN;
    }

    /** Case-insensitive lookup; returns {@code null} for an unknown/blank value. */
    public static Role from(String value) {
        if (value == null) {
            return null;
        }
        for (Role role : values()) {
            if (role.name().equalsIgnoreCase(value.trim())) {
                return role;
            }
        }
        return null;
    }
}
