package com.aulara.organization.domain.enums;

/**
 * Invoice lifecycle (Phase 17). A record of what was billed and whether it was settled — Aulara
 * executes no payments, so PAID means "a human confirmed the money arrived", not "a card was charged".
 *
 * <p>DRAFT → ISSUED → PAID is the happy path. VOID is reachable from DRAFT or ISSUED and requires a
 * stated reason; a PAID invoice cannot be voided, because unmaking a settled payment is an accounting
 * event (a credit note), not an edit.
 */
public enum InvoiceStatus {
    DRAFT,
    ISSUED,
    PAID,
    VOID;

    public boolean canBeIssued() {
        return this == DRAFT;
    }

    public boolean canBePaid() {
        return this == ISSUED;
    }

    public boolean canBeVoided() {
        return this == DRAFT || this == ISSUED;
    }
}
