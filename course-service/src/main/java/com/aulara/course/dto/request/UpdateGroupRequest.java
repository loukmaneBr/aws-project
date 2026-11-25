package com.aulara.course.dto.request;

import jakarta.validation.constraints.Min;

/** PATCH payload — every field optional; only non-null fields are applied. */
public record UpdateGroupRequest(
        String name,
        Long teacherId,
        @Min(1) Integer capacity
) {
}
