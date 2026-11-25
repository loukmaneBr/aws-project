package com.aulara.organization.exception;

/** An uploaded school image exceeds its size limit (logo 1 MB, cover / gallery photo 5 MB) — a 413. */
public class MediaTooLargeException extends RuntimeException {

    public MediaTooLargeException(String message) {
        super(message);
    }
}
