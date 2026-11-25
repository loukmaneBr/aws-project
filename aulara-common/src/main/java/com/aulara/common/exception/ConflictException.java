package com.aulara.common.exception;

/**
 * Thrown when a request conflicts with current state (e.g. duplicate email, a second active
 * subscription). Mapped to HTTP 409.
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
