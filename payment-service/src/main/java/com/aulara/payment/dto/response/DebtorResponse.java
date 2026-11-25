package com.aulara.payment.dto.response;

import java.math.BigDecimal;

/** One line of the debtors feed (Phase 19): a student and their net outstanding. Aging arrives in Phase 20. */
public record DebtorResponse(
        Long studentId,
        BigDecimal outstanding
) {
}
