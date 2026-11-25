package com.aulara.organization.exception;

/** Wrong or unconfigured platform-admin credentials. Deliberately generic (mapped to 401). */
public class InvalidPlatformCredentialsException extends RuntimeException {

    public InvalidPlatformCredentialsException() {
        super("Invalid platform credentials");
    }
}
