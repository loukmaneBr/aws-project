package com.aulara.common.error;

/**
 * Machine-readable authentication failures (BUILD_PLAN_V3 Phase 14), carried in {@link ApiError#code()}
 * so a client can branch without parsing prose. All of these arrive as HTTP 401; what differs is what
 * the client should do next.
 */
public enum AuthErrorCode {

    /** The refresh token is unknown or malformed — treat as signed out. */
    REFRESH_INVALID,
    /** The refresh token passed its 30-day life — sign in again. */
    REFRESH_EXPIRED,
    /**
     * An already-rotated refresh token was presented: it leaked. The whole device family is revoked
     * on the spot, so every token from that login stops working — sign in again.
     */
    REFRESH_REUSED,
    /** The family was revoked (logout, password change, or deactivation) — sign in again. */
    REFRESH_REVOKED;

    /** The snake_case token used on the wire. */
    public String code() {
        return name().toLowerCase();
    }
}
