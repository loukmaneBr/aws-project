package com.aulara.subscription.dto.response;

import java.time.LocalDate;
import java.util.List;

/** Dashboard KPI + "Attention Needed" feed (prototype §3.1). */
public record SubscriptionStatsResponse(
        long activeCount,
        long expiringSoonCount,
        List<ExpiringSoonEntry> expiringSoon
) {
    public record ExpiringSoonEntry(Long subscriptionId, Long studentId, LocalDate endDate, Integer sessionsLeft) {
    }
}
