package com.aulara.session.client.dto;

/**
 * Slice of course-service's GroupResponse — a scheduled cohort of a course. {@code teacherId} and
 * {@code branchId} are denormalized onto sessions/templates; {@code courseId} is the sellable program the
 * session's attendance is billed against.
 */
public record GroupDto(Long id, Long courseId, String name, Long teacherId, Integer capacity,
                       Long branchId, String status, long enrolledCount) {
}
