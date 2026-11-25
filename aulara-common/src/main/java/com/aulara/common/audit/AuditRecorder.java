package com.aulara.common.audit;

import com.aulara.common.security.TenantContext;

/**
 * Uniform accountability trail (BUILD_PLAN_V3 Phase 26). One entry per sensitive mutation — who did
 * what to which entity, with a human-readable before/after summary and, where required, a reason —
 * written <b>inside the mutating transaction</b> to a per-service {@code audit_log} table, so an
 * audited change and its record commit or roll back together (a rolled-back mutation leaves no
 * phantom audit line, and a committed one is never lost).
 *
 * <p>The actor is taken from the request context ({@code CurrentUser}); the subject org is either the
 * caller's tenant ({@link #record}) or an explicit one ({@link #recordFor}) — platform/system ops act
 * on an org without being <em>in</em> its tenant context, so they name the subject org directly, and
 * the tenant's own audit query (org-scoped) still surfaces the change. The table is append-only by
 * discipline — the app is granted no update/delete path to it.
 */
public interface AuditRecorder {

    /**
     * @param organizationId the subject org (the tenant the entry belongs to), may be null for
     *                       genuinely org-less actions
     * @param action         the verb, e.g. {@code user.deactivated}, {@code charge.voided}
     * @param entityType     the subject kind, e.g. {@code User}, {@code Charge}
     * @param entityId       the subject id (stringified), may be null
     * @param summary        a short human-readable description of the change (before → after)
     * @param reason         the caller-supplied justification where the action requires one, else null
     */
    void recordFor(Long organizationId, String action, String entityType, String entityId,
                   String summary, String reason);

    /** Records against the caller's current tenant ({@link TenantContext}). */
    default void record(String action, String entityType, String entityId, String summary, String reason) {
        recordFor(TenantContext.orgIdOrNull(), action, entityType, entityId, summary, reason);
    }

    /** Tenant-scoped, no reason, stringifying the id. */
    default void record(String action, String entityType, Object entityId, String summary) {
        record(action, entityType, entityId == null ? null : String.valueOf(entityId), summary, null);
    }

    /** Tenant-scoped, reason-carrying, stringifying the id. */
    default void record(String action, String entityType, Object entityId, String summary, String reason) {
        record(action, entityType, entityId == null ? null : String.valueOf(entityId), summary, reason);
    }

    /** Explicit-org (platform/system), stringifying the id. */
    default void recordFor(Long organizationId, String action, String entityType, Object entityId,
                           String summary, String reason) {
        recordFor(organizationId, action, entityType, entityId == null ? null : String.valueOf(entityId),
                summary, reason);
    }
}
