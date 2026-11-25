package com.aulara.organization.exception;

import org.springframework.http.HttpStatus;

/**
 * A signup-funnel failure carrying a machine-readable {@code code} (Phase 25) — {@code slug_taken},
 * {@code verification_expired}, {@code invalid_token}, {@code disposable_email} — so a client branches
 * on the reason rather than parsing prose.
 */
public class SignupException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public SignupException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
