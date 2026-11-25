package com.aulara.course.dto.response;

/**
 * A course in the catalogue — the sellable program. Teacher, capacity and schedule live on its groups, not
 * here. {@code enrolledCount} = ACTIVE enrollments across all its groups; {@code branchId} is null for
 * org-wide courses; {@code status} is ACTIVE or ARCHIVED.
 */
public record CourseResponse(Long id, String name, Long branchId, String status, long enrolledCount) {
}
