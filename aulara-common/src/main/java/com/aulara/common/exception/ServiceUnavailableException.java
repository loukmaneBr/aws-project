package com.aulara.common.exception;

/**
 * Thrown when a required downstream service cannot be reached (connection failure, timeout, or an
 * open circuit breaker). The caller fails the request rather than silently skipping validation.
 * Mapped to HTTP 503.
 */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }
}
