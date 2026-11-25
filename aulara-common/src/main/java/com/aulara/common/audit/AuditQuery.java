package com.aulara.common.audit;

import java.util.List;

/**
 * Read side of the audit trail (Phase 26): always organization-scoped — a query can never reach
 * another tenant's rows — with optional narrowing to an entity type / id, newest first, paginated.
 * There is deliberately no cross-service aggregator; each service answers for its own trail.
 */
public interface AuditQuery {

    List<AuditEntry> find(long organizationId, String entityType, String entityId, int page, int size);

    long count(long organizationId, String entityType, String entityId);
}
