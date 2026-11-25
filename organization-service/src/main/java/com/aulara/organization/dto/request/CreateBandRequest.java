package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Creates a price band on a plan (Phase F). Prices are data — a placeholder {@code 0.00} is valid; the
 * operator sets real numbers (and the product currency, e.g. {@code DZD}) with design partners.
 */
public record CreateBandRequest(
        @NotBlank @Size(max = 40) String code,
        @NotNull @Positive Integer maxActiveStudents,
        @NotNull @PositiveOrZero BigDecimal monthlyPrice,
        @NotNull @PositiveOrZero BigDecimal annualPrice,
        @NotBlank @Size(min = 3, max = 3) String currency,
        Integer sortOrder,
        /** Optional: the teacher limit (default: a fifth of the student cap, at least 5). */
        @Positive Integer maxActiveTeachers
) {
    public CreateBandRequest(String code, Integer maxActiveStudents, BigDecimal monthlyPrice, BigDecimal annualPrice,
                             String currency, Integer sortOrder) {
        this(code, maxActiveStudents, monthlyPrice, annualPrice, currency, sortOrder, null);
    }

}
