package com.aulara.payment.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One row of the allocation ledger (Phase 19): signed amount, and the row it reverses if any. */
public record AllocationResponse(
        Long id,
        Long paymentId,
        Long chargeId,
        BigDecimal amount,
        Long reversesAllocationId,
        LocalDateTime createdAt
) {
}
