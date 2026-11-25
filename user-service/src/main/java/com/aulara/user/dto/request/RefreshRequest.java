package com.aulara.user.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Exchanges a refresh token for a new access token and its rotated successor (Phase 14). */
public record RefreshRequest(@NotBlank String refreshToken) {
}
