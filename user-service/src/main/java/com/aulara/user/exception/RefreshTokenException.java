package com.aulara.user.exception;

import com.aulara.common.error.AuthErrorCode;

/**
 * A refresh attempt was refused. Maps to HTTP 401 carrying {@link AuthErrorCode} so the client knows
 * whether to retry, or to sign in again (Phase 14).
 */
public class RefreshTokenException extends RuntimeException {

    private final AuthErrorCode code;

    public RefreshTokenException(AuthErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public AuthErrorCode code() {
        return code;
    }
}
