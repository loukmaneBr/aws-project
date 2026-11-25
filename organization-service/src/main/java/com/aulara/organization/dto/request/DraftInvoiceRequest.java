package com.aulara.organization.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Drafts an invoice for a billing period; the list price comes from the tenant's band (or an active
 * intro price), not the client. An optional discount (Phase J) may be given as a percent OR a fixed
 * amount; either way a {@code discountReason} is required when a discount is present (enforced in the
 * service, so an empty request stays a plain, full-price draft).
 */
public record DraftInvoiceRequest(
        @NotNull LocalDate periodStart,
        @NotNull LocalDate periodEnd,
        @Size(max = 500) String notes,
        @Min(0) @Max(100) Integer discountPercent,
        @PositiveOrZero BigDecimal discountAmount,
        @Size(max = 500) String discountReason
) {
}
