package com.aulara.common.exception;

/**
 * Thrown when the current identity lacks the required role, or no trusted identity is present on
 * a protected endpoint. Mapped to HTTP 403.
 */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
