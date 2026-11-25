package com.aulara.payment.dto.request;

import com.aulara.payment.domain.enums.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Admin "Record Payment" payload (prototype §3.6). {@code paidAt} defaults to today when null. */
public record RecordPaymentRequest(
        @NotNull Long subscriptionId,
        @NotNull Long studentId,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        @NotNull PaymentMethod method,
        LocalDate paidAt,
        Long branchId
) {
}
