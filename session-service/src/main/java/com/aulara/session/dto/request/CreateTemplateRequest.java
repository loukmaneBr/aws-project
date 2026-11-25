package com.aulara.session.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Create a weekly schedule template (Phase 22) for a group. {@code teacherId} defaults to the group's
 * teacher when omitted; {@code roomId} is optional but must sit in the group's branch; {@code activeUntil}
 * null = open-ended.
 */
public record CreateTemplateRequest(
        @NotNull Long groupId,
        Long teacherId,
        Long roomId,
        @NotNull DayOfWeek weekday,
        @NotNull LocalTime startTime,
        @NotNull @Min(1) Integer durationMinutes,
        @NotNull LocalDate activeFrom,
        LocalDate activeUntil
) {
}
