package com.aulara.session.client.dto;

/** Slice of course-service's CourseResponse — enough to resolve a course's display name. */
public record CourseDto(Long id, String name, Long branchId, String status, long enrolledCount) {
}
