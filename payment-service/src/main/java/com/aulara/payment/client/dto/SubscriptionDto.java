package com.aulara.payment.client.dto;

/** Slice of subscription-service's SubscriptionResponse — enough to validate a payment target. */
public record SubscriptionDto(Long id, Long studentId, String status) {
}
