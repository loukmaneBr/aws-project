package com.aulara.user.exception;

/**
 * Unknown email or wrong password. Deliberately generic (does not reveal which) to avoid leaking
 * which emails are registered. Maps to HTTP 401.
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid email or password");
    }
}
