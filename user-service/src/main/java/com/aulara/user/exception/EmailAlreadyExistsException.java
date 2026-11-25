package com.aulara.user.exception;

import com.aulara.common.exception.ConflictException;

/** Registration with an email already in use. Maps to HTTP 409 via the shared handler. */
public class EmailAlreadyExistsException extends ConflictException {

    public EmailAlreadyExistsException(String email) {
        super("A user with email '" + email + "' already exists");
    }
}
