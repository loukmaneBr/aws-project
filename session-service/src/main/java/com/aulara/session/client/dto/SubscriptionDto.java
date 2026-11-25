package com.aulara.session.client.dto;

/** Slice of subscription-service's SubscriptionResponse — enough for the attendance activity gate. */
public record SubscriptionDto(Long id, Long studentId, Integer sessionsLeft, String status) {
}
