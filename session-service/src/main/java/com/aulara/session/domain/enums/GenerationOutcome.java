package com.aulara.session.domain.enums;

/**
 * What the generator did for one template occurrence (Phase 22). Recorded on the generation ledger so a
 * run is fully auditable — nothing is ever silently dropped.
 */
public enum GenerationOutcome {
    /** A session was materialized for the occurrence. */
    CREATED,
    /** The occurrence fell on an org holiday and was skipped. */
    SKIPPED_HOLIDAY,
    /** A teacher/room conflict blocked the occurrence; no session was created (surfaced, never silent). */
    CONFLICT
}
