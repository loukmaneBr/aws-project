package com.aulara.common.exception;

import com.aulara.common.error.WriteRejectionCode;

/**
 * A write was refused for a reason the client can act on programmatically (Phase 13's vocabulary,
 * surfaced as a code in Phase 16 so an offline client can triage a replayed operation without parsing
 * prose). Maps to HTTP 409 with {@link WriteRejectionCode} in the error body's {@code code} field.
 *
 * <p>Used for rejections a queued operation can hit on replay — {@code op_expired},
 * {@code session_locked} — where the client must park the operation for a human rather than retry it.
 */
public class WriteRejectedException extends RuntimeException {

    private final WriteRejectionCode code;

    public WriteRejectedException(WriteRejectionCode code, String message) {
        super(message);
        this.code = code;
    }

    public WriteRejectionCode code() {
        return code;
    }
}
