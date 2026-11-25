package com.aulara.session.dto.response;

import java.time.LocalDate;

/** An organization holiday (Phase 21). */
public record HolidayResponse(
        Long id,
        LocalDate date,
        String label
) {
}
