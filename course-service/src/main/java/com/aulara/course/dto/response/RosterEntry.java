package com.aulara.course.dto.response;

import com.aulara.course.domain.enums.EntitlementStatus;

import java.time.LocalDateTime;

/**
 * One enrolled student on a course roster (names resolved from user-service). {@code entitlement} is the
 * student's plan status for this course (Phase C, D3), read from subscription-service and fail-open to
 * {@link EntitlementStatus#UNKNOWN} when that read is unavailable.
 */
public record RosterEntry(Long studentId, String name, LocalDateTime enrolledAt, EntitlementStatus entitlement) {
}
