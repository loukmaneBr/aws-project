package com.aulara.notification.dispatch;

/** A failed provider send — thrown so the dispatch listener retries and, on exhaustion, dead-letters. */
public class EmailSendException extends RuntimeException {

    public EmailSendException(String message, Throwable cause) {
        super(message, cause);
    }

    public EmailSendException(String message) {
        super(message);
    }
}
