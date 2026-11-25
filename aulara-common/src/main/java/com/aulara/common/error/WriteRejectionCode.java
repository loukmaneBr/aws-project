package com.aulara.common.error;

/**
 * The machine-readable vocabulary a client (notably the future offline client, Phase 16+) parks a
 * rejected write under, so a queued operation can be triaged without parsing human prose
 * (BUILD_PLAN_V3 Phase 13 "write safety" table). The HTTP status carries the immediate signal
 * (409 conflict, 400 validation); this enum names the specific reason within it.
 */
public enum WriteRejectionCode {

    /** The idempotency key was already used — the first outcome is returned, not re-executed. */
    DUPLICATE_OPERATION,
    /** An optimistic-lock conflict: the row was modified concurrently (409). Retry with fresh state. */
    VERSION_CONFLICT,
    /** The client-supplied {@code occurredAt} is in the future or outside the accepted window (400). */
    OCCURRED_AT_INVALID,
    /** A queued operation is older than the window the server still accepts (rejected on replay). */
    OP_EXPIRED,
    /** Attendance submitted for a session that is closed/locked to further edits. */
    SESSION_LOCKED,
    /** Attendance references a student not on the session roster. */
    ROSTER_MISMATCH,
    /** The subscription is expired/inactive and cannot back the write. */
    SUBSCRIPTION_INACTIVE;

    /** The snake_case token used on the wire and in client rules. */
    public String code() {
        return name().toLowerCase();
    }
}
