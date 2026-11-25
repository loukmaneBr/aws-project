package com.aulara.payment.dto.request;

import com.aulara.payment.domain.enums.ChargeType;
import com.aulara.payment.domain.enums.InstallmentCadence;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Create an installment plan (Phase 19). Generates {@code installmentCount} charges at once whose
 * amounts sum <b>exactly</b> to {@code totalAmount}; the last installment absorbs the rounding remainder.
 * Plans are discount-free — a discounted plan is expressed by lowering the total.
 */
public record CreateInstallmentPlanRequest(
        @NotNull Long studentId,
        @NotNull ChargeType type,
        @NotNull @DecimalMin("0.01") BigDecimal totalAmount,
        @NotNull @Min(1) @Max(24) Integer installmentCount,
        @NotNull LocalDate firstDueDate,
        @NotNull InstallmentCadence cadence,
        String currency,
        Long branchId
) {
}
