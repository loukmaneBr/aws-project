package com.aulara.course.dto.response;

/**
 * A scheduled group of a course. {@code enrolledCount} = ACTIVE enrollments in this group (drives the
 * capacity usage bar); {@code branchId} is null for org-wide courses; {@code status} is ACTIVE or ARCHIVED.
 */
public record GroupResponse(Long id, Long courseId, String name, Long teacherId, Integer capacity,
                            Long branchId, String status, long enrolledCount) {
}
