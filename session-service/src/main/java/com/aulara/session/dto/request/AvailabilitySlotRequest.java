package com.aulara.session.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalTime;

/** One weekly working-hours window for a teacher (Phase L). {@code branchId} is an optional hint. */
public record AvailabilitySlotRequest(
        @NotNull @Min(1) @Max(7) Integer dayOfWeek,
        @NotNull LocalTime startTime,
        @NotNull LocalTime endTime,
        Long branchId
) {
}
