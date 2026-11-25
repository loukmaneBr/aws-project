package com.aulara.payment.dto.response;

import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.domain.enums.ChargeType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The parent-visible balance (Phase 19), the strict subset a family may see: what is owed, when, and
 * whether it is paid. It deliberately carries <b>no</b> discount amount, <b>no</b> discount reason, and
 * <b>no</b> voided history — {@code amount} is simply the net payable. Internal money reasoning stays in
 * {@link StudentBalanceResponse}, which only staff can read.
 */
public record FamilyBalanceResponse(
        Long studentId,
        String currency,
        BigDecimal totalOutstanding,
        BigDecimal creditOnAccount,
        List<Item> items
) {
    public record Item(
            ChargeType type,
            BigDecimal amount,
            LocalDate dueDate,
            ChargeStatus status,
            BigDecimal outstanding
    ) {
    }
}
