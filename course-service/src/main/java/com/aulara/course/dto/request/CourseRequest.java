package com.aulara.course.dto.request;

import jakarta.validation.constraints.NotBlank;

/**
 * Create payload for a course (the sellable program). Teacher and capacity belong to its groups, not the
 * course. {@code branchId} is optional (null = an org-wide course).
 */
public record CourseRequest(
        @NotBlank String name,
        Long branchId
) {
}
