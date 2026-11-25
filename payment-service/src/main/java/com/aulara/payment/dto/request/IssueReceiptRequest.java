package com.aulara.payment.dto.request;

import jakarta.validation.constraints.NotNull;

/** On-demand receipt issuance (Phase 20): issue (or return the existing) receipt for a payment. */
public record IssueReceiptRequest(
        @NotNull Long paymentId
) {
}
