package com.aulara.subscription.dto.response;

import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.domain.enums.SubscriptionType;

import java.math.BigDecimal;
import java.time.LocalDate;

public record SubscriptionResponse(
        Long id,
        Long studentId,
        Long courseId,
        SubscriptionType type,
        Integer totalSessions,
        Integer usedSessions,
        Integer sessionsLeft,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal price,
        SubscriptionStatus status,
        /** Server-clock checkpoint for offline sync (Phase 16). */
        java.time.LocalDateTime updatedAt
) {
}
