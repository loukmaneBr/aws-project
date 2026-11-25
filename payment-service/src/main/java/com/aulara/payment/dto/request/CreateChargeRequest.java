package com.aulara.payment.dto.request;

import com.aulara.payment.domain.enums.ChargeType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Issue a single charge (Phase 19). {@code discountAmount} is optional (default 0) and applied at
 * issue-time; its {@code reason} is internal and never shown to a parent. {@code currency} defaults to
 * the org's configured currency when omitted.
 */
public record CreateChargeRequest(
        @NotNull Long studentId,
        @NotNull ChargeType type,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        @DecimalMin("0.00") BigDecimal discountAmount,
        String discountReason,
        String currency,
        @NotNull LocalDate dueDate,
        Long branchId
) {
}
