package com.aulara.course.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Create payload for a group of a course. The course comes from the path; the group's branch is
 * denormalized from that course, so only its own name, teacher and capacity are supplied here.
 */
public record GroupRequest(
        @NotBlank String name,
        @NotNull Long teacherId,
        @NotNull @Min(1) Integer capacity
) {
}
