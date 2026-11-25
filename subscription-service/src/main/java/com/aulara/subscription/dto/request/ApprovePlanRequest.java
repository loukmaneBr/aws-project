package com.aulara.subscription.dto.request;

import com.aulara.subscription.domain.enums.SubscriptionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The plan details an admin supplies when approving a FIRST_PLAN request: the student and course come
 * from the stored request (the admin cannot retarget them), so only the commercial terms live here.
 * {@code totalSessions} is required for a PACK, null/ignored for a time-based MONTHLY plan (validated
 * in the service, as with {@link CreateSubscriptionRequest}).
 */
public record ApprovePlanRequest(
        @NotNull SubscriptionType type,
        @Min(1) Integer totalSessions,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull @DecimalMin("0.0") BigDecimal price
) {
}
