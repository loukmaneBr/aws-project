package com.aulara.course.dto.request;

import jakarta.validation.constraints.NotNull;

public record EnrollRequest(@NotNull Long studentId) {
}
