package com.aulara.payment.domain.enums;

/**
 * The lifecycle position of a charge (Phase 19). <b>Derived, never stored</b> — the {@code statusFor}
 * discipline: computed from the charge's payable, the money allocated to it, and today's date, so it
 * can never drift out of sync with the allocations that define it. The one exception is {@link #VOID},
 * which is a recorded fact (a compensating decision) rather than a function of allocations.
 */
public enum ChargeStatus {
    /** Nothing allocated yet, not past due. */
    OPEN,
    /** Some but not all of the payable is covered, not past due. */
    PARTIAL,
    /** Fully covered. */
    PAID,
    /** Past its due date with money still outstanding (takes precedence over OPEN/PARTIAL). */
    OVERDUE,
    /** Cancelled by an admin as a compensating entry; kept for history, excluded from balances. */
    VOID
}
