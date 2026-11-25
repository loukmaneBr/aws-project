package com.aulara.subscription.dto.response;

import com.aulara.subscription.domain.enums.RenewalStatus;

import java.time.LocalDateTime;

/** {@code firstPlan} tells the admin queue which approval path an entry needs (clone vs create-with-details). */
public record RenewalRequestResponse(
        Long id,
        Long subscriptionId,
        Long studentId,
        Long courseId,
        Long requestedByUserId,
        RenewalStatus status,
        boolean firstPlan,
        LocalDateTime createdAt
) {
}
