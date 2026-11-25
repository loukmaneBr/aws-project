package com.aulara.subscription.dto.request;

import com.aulara.subscription.domain.enums.SubscriptionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/** {@code courseId} (Phase B): a plan entitles the student to one course. */
public record CreateSubscriptionRequest(
        @NotNull Long studentId,
        @NotNull Long courseId,
        @NotNull SubscriptionType type,
        // Phase D: required for PACK (validated in the service), null/ignored for a time-based MONTHLY plan.
        @Min(1) Integer totalSessions,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull @DecimalMin("0.0") BigDecimal price
) {
}
