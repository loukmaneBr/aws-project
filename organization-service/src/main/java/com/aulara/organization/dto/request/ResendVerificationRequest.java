package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Requests a fresh verification email for a pending org, by slug (Phase 25). Enumeration-safe. */
public record ResendVerificationRequest(@NotBlank String slug) {
}
