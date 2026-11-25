package com.aulara.session.domain.enums;

/**
 * Session state machine (spec §4.1): PLANNED is the only non-terminal state.
 * RESCHEDULED rows are superseded by a new PLANNED row.
 */
public enum SessionStatus {
    PLANNED,
    COMPLETED,
    CANCELLED,
    RESCHEDULED
}
