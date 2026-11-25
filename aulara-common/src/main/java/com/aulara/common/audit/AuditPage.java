package com.aulara.common.audit;

import java.util.List;

/** The uniform audit-query response: one page of entries plus the total for the same filter. */
public record AuditPage(List<AuditEntry> items, long total, int page, int size) {
}
