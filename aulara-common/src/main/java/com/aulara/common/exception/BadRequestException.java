package com.aulara.common.exception;

/**
 * Thrown for semantically invalid requests not covered by bean validation. Mapped to HTTP 400.
 */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
