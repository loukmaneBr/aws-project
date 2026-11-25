package com.aulara.user.dto.response;

import com.aulara.common.security.Role;

/**
 * Returned by login and refresh (Phase 14 contract v2): a short-lived access {@code token} plus the
 * rotating {@code refreshToken} that mints its successors. {@code expiresInSeconds} is the access
 * token's life, so a client can refresh proactively instead of waiting for a 401.
 */
public record AuthResponse(String token, String refreshToken, Role role, Long userId, long expiresInSeconds) {
}
