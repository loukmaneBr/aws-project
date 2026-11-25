package com.aulara.payment.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Void a charge (Phase 19). A reason is mandatory — a void is an audited compensating decision. */
public record VoidChargeRequest(
        @NotBlank String reason
) {
}
