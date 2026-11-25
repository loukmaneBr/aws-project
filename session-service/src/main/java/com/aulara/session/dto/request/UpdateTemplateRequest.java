package com.aulara.session.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Update a template (Phase 22). Editing it reconciles only <b>future, unmarked</b> generated sessions;
 * attendance-bearing and past sessions are untouched. {@code teacherId} null keeps the current teacher.
 */
public record UpdateTemplateRequest(
        Long teacherId,
        Long roomId,
        @NotNull DayOfWeek weekday,
        @NotNull LocalTime startTime,
        @NotNull @Min(1) Integer durationMinutes,
        @NotNull LocalDate activeFrom,
        LocalDate activeUntil,
        boolean active
) {
}
