package com.aulara.session.dto.response;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;

/** A weekly schedule template (Phase 22). */
public record TemplateResponse(
        Long id,
        Long courseId,
        Long groupId,
        Long teacherId,
        Long roomId,
        Long branchId,
        DayOfWeek weekday,
        LocalTime startTime,
        Integer durationMinutes,
        LocalDate activeFrom,
        LocalDate activeUntil,
        boolean active
) {
}
