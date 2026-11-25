package com.aulara.payment.dto.response;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The print-ready receipt payload (Phase 20). {@code snapshot} is the immutable JSON frozen at issue
 * time, embedded inline (parsed from storage) so the client renders exactly what was issued — reprints
 * are identical forever.
 */
public record ReceiptResponse(
        Long id,
        String number,
        Long paymentId,
        Long studentId,
        BigDecimal amount,
        Long branchId,
        LocalDateTime issuedAt,
        JsonNode snapshot
) {
}
