package com.aulara.session.dto.response;

/** Dashboard KPI + attention-queue numbers owned by session-service (prototype §3.1). */
public record SessionStatsResponse(long sessionsToday, long pendingChangeRequests) {
}
