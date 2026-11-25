package com.aulara.course.domain.enums;

/**
 * A roster student's plan status on the course (Phase C, D3), as read from subscription-service.
 * {@code UNKNOWN} is the fail-open value: it means the entitlement could not be read (subscription-service
 * unavailable, or an unrecognized status), never that the student has no plan — that is {@code NONE}.
 */
public enum EntitlementStatus {
    UNKNOWN,
    NONE,
    ACTIVE,
    EXPIRING_SOON,
    EXPIRED;

    /** Maps a subscription-service wire value to this enum; anything unrecognized reads as {@link #UNKNOWN}. */
    public static EntitlementStatus from(String wire) {
        if (wire == null || wire.isBlank()) {
            return UNKNOWN;
        }
        try {
            return valueOf(wire.trim());
        } catch (IllegalArgumentException ex) {
            return UNKNOWN;
        }
    }
}
