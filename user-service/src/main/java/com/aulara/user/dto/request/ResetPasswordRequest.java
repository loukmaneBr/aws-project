package com.aulara.user.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Completes password recovery: redeems the token and sets a new password (Phase 25, R1-A). */
public record ResetPasswordRequest(@NotBlank String token, @NotBlank @Size(min = 8, max = 100) String newPassword) {
}
