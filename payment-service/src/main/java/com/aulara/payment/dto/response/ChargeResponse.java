package com.aulara.payment.dto.response;

import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.domain.enums.ChargeType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * The staff-facing view of a charge (Phase 19): the full internal picture including the gross amount,
 * the discount and its reason, and the derived status with how much is covered and outstanding. The
 * parent-facing view ({@link FamilyBalanceResponse}) deliberately omits the discount and internal notes.
 */
public record ChargeResponse(
        Long id,
        Long studentId,
        ChargeType type,
        BigDecimal amount,
        BigDecimal discountAmount,
        String discountReason,
        BigDecimal payable,
        String currency,
        LocalDate dueDate,
        ChargeStatus status,
        BigDecimal covered,
        BigDecimal outstanding,
        boolean voided,
        String voidReason,
        Long installmentPlanId,
        Integer installmentNumber,
        Long createdByUserId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Long version
) {
}
