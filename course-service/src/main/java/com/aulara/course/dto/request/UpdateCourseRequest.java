package com.aulara.course.dto.request;

/** PATCH payload — every field optional; only non-null fields are applied (spec §3 Courses). */
public record UpdateCourseRequest(
        String name,
        Long branchId
) {
}
