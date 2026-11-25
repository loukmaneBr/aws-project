package com.aulara.session.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** Add an organization holiday (Phase 21). One per date. */
public record CreateHolidayRequest(
        @NotNull LocalDate date,
        @NotBlank String label
) {
}
