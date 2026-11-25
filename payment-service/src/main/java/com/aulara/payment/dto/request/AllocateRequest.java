package com.aulara.payment.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/** Manual allocation override (Phase 19): apply {@code amount} of a payment to a specific charge. */
public record AllocateRequest(
        @NotNull Long paymentId,
        @NotNull @DecimalMin("0.01") BigDecimal amount
) {
}
