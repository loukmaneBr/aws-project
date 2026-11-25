package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Redeems the emailed verification token, activating the org and its owner (Phase 25). */
public record VerifySignupRequest(@NotBlank String token) {
}
