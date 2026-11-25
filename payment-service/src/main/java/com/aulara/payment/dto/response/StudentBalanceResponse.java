package com.aulara.payment.dto.response;

import java.math.BigDecimal;
import java.util.List;

/**
 * A student's full receivables position for the desk (Phase 19), derived — never stored. {@code netBalance}
 * is {@code outstanding − creditOnAccount}: positive means the family owes, negative means they are in
 * credit. {@code charges} carries the per-charge breakdown including voided history.
 */
public record StudentBalanceResponse(
        Long studentId,
        String currency,
        BigDecimal totalPayable,
        BigDecimal totalPaid,
        BigDecimal outstanding,
        BigDecimal creditOnAccount,
        BigDecimal netBalance,
        List<ChargeResponse> charges
) {
}
