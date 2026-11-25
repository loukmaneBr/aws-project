package com.aulara.user.dto.request;

/**
 * Optional logout body (Phase 14): supplying the device's {@code refreshToken} revokes that whole
 * family, so the session cannot be resumed even while the access token is still within its hour.
 */
public record LogoutRequest(String refreshToken) {
}
