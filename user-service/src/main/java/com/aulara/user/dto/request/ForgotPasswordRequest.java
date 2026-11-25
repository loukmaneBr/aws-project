package com.aulara.user.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Starts password recovery (Phase 25, R1-A). The slug scopes the email to a tenant. Enumeration-safe. */
public record ForgotPasswordRequest(@NotBlank String slug, @NotBlank @Email String email) {
}
