package com.aulara.organization.dto.request;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Edits a band in place (Phase F). Every field is optional — only the ones supplied change, and each
 * change is recorded. A {@code maxActiveStudents} change is re-fanned-out to the entitlement cache; a
 * price change applies to the next draft/renewal only (issued invoices already snapshot their amount).
 */
public record EditBandRequest(
        @Positive Integer maxActiveStudents,
        @PositiveOrZero BigDecimal monthlyPrice,
        @PositiveOrZero BigDecimal annualPrice,
        @Size(min = 3, max = 3) String currency,
        Integer sortOrder,
        @Positive Integer maxActiveTeachers
) {
    public EditBandRequest(Integer maxActiveStudents, BigDecimal monthlyPrice, BigDecimal annualPrice,
                           String currency, Integer sortOrder) {
        this(maxActiveStudents, monthlyPrice, annualPrice, currency, sortOrder, null);
    }

}
