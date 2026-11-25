package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Grants a tenant an introductory price until a date (Phase J). Invoicing uses it while it is in force;
 * a reason is mandatory and audited, the same discipline as voiding an invoice.
 */
public record SetIntroPriceRequest(
        @NotNull @PositiveOrZero BigDecimal price,
        @NotNull LocalDate until,
        @NotBlank @Size(max = 500) String reason
) {
}
