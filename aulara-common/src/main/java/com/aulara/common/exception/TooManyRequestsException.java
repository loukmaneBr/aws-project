package com.aulara.common.exception;

/**
 * Thrown when a caller has exceeded an abuse threshold (e.g. per-account failed-login backoff, SEC-001).
 * Mapped to HTTP 429. The message must never reveal whether the targeted account exists — the same
 * response is returned for any over-threshold key so it cannot become an enumeration oracle.
 */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
