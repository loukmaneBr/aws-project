package com.aulara.user.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Authenticated password change (Phase 14 / R1-A). The current password proves it is really the
 * account holder; {@code refreshToken} is optional and, when present, keeps the calling device signed
 * in while every other device is signed out.
 */
public record ChangePasswordRequest(
        @NotBlank String currentPassword,
        @NotBlank @Size(min = 8, max = 100) String newPassword,
        String refreshToken
) {
}
