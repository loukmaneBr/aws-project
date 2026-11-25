package com.aulara.subscription.dto.response;

/**
 * One student's plan status on a course, for a roster's entitlement badges (Phase C, D3).
 * {@code status} is one of {@code NONE} (no plan for this course), {@code ACTIVE}, {@code EXPIRING_SOON}
 * or {@code EXPIRED} — the {@link com.aulara.subscription.domain.enums.SubscriptionStatus} names plus NONE.
 */
public record EntitlementResponse(Long studentId, String status) {
}
