package com.aulara.common.security;

/**
 * The closed catalog of delegable write capabilities (Phase K). A staff account carries an explicit
 * subset; {@code OWNER}/{@code ORG_ADMIN} implicitly hold every one. A capability check is always ALSO
 * bounded by branch scope ({@link CurrentUserContext#branchScope()}), so a grant lets a staff member act
 * only within their branch(es).
 *
 * <p>Owner-only powers — billing/plan, admin management, org deletion — are deliberately NOT here: they
 * stay role-gated ({@code requireOwner}) and are never delegable through a capability.
 */
public enum Capability {
    RECORD_PAYMENT,
    VIEW_FINANCE,
    MARK_ATTENDANCE,
    MANAGE_SESSIONS,
    MANAGE_SCHEDULE_TEMPLATES,
    DECIDE_CHANGE_REQUESTS,
    MANAGE_ENROLLMENTS,
    MANAGE_COURSES,
    MANAGE_ROOMS,
    MANAGE_USERS,
    RUN_REPORTS,
    MANAGE_SUBSCRIPTIONS;

    /** Case-insensitive lookup; {@code null} for an unknown/blank value (a stale token cap is ignored). */
    public static Capability from(String value) {
        if (value == null) {
            return null;
        }
        for (Capability capability : values()) {
            if (capability.name().equalsIgnoreCase(value.trim())) {
                return capability;
            }
        }
        return null;
    }
}
