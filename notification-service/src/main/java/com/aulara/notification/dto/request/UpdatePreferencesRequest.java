package com.aulara.notification.dto.request;

/**
 * Partial toggle update — only non-null fields are applied. {@code inAppEnabled} is exposed so the
 * floor rule is explicit at the API, but setting it to {@code false} is rejected (Phase 24 §916).
 */
public record UpdatePreferencesRequest(Boolean inAppEnabled, Boolean pushEnabled, Boolean emailEnabled,
                                       Boolean attendanceReminders) {
}
