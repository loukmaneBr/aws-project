package com.aulara.payment.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * The frozen money picture stored inside a receipt (Phase 20). Serialized to JSON once at issue time
 * and never changed — a reprint deserializes exactly this, whatever the live balance later becomes.
 * It carries the payment, how that payment was applied to charges, and the org/branch identity; the
 * print layer (frontend) adds letterhead. No discount reasons or internal notes appear here.
 */
public record ReceiptSnapshot(
        String receiptNumber,
        LocalDateTime issuedAt,
        Long organizationId,
        Long branchId,
        PaymentLine payment,
        List<AllocationLine> allocations,
        BigDecimal allocatedTotal,
        BigDecimal unallocatedCredit
) {
    public record PaymentLine(Long paymentId, Long studentId, BigDecimal amount, String method, LocalDate paidAt) {
    }

    public record AllocationLine(Long chargeId, String chargeType, BigDecimal amount) {
    }
}
