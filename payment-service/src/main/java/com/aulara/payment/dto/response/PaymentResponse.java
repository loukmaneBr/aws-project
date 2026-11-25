package com.aulara.payment.dto.response;

import com.aulara.payment.domain.enums.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** {@code updatedAt} is the server-clock checkpoint an offline client syncs against (Phase 16). */
public record PaymentResponse(
        Long id,
        Long subscriptionId,
        Long studentId,
        BigDecimal amount,
        PaymentMethod method,
        LocalDate paidAt,
        Long recordedByUserId,
        LocalDateTime updatedAt
) {
}
