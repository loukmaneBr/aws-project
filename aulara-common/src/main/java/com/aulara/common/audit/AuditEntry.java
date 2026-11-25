package com.aulara.common.audit;

import java.time.LocalDateTime;

/** A read view of one audit-trail row (Phase 26), returned by the per-service audit query API. */
public record AuditEntry(
        Long id,
        Long organizationId,
        Long actorUserId,
        String actorRole,
        String action,
        String entityType,
        String entityId,
        String summary,
        String reason,
        LocalDateTime at) {
}
