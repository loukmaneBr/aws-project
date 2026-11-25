package com.aulara.organization.domain.enums;

/**
 * The commercial state of a tenant's Aulara subscription (Phase 17) — what the <em>centre</em> owes
 * <em>us</em>, never to be confused with a family's plan in subscription-service.
 *
 * <p>Only two transitions are automatic: TRIALING → PAST_DUE when a trial lapses, and PAST_DUE →
 * ACTIVE when an invoice is marked paid. <b>Nothing ever auto-suspends</b> — cutting a paying centre
 * off from its own operational data is a decision a human makes, and usage limits never trigger it.
 */
public enum SaasSubscriptionStatus {

    /** Evaluating, full access, no invoice yet. */
    TRIALING,
    /** Paid up (or explicitly granted) — the normal state. */
    ACTIVE,
    /** A trial lapsed or an invoice went unpaid. Access continues; this is a billing signal. */
    PAST_DUE,
    /** Access blocked. Only ever set deliberately by a platform operator. */
    SUSPENDED,
    /** The centre left. Terminal for commercial purposes; data is untouched. */
    CANCELLED;

    /** Whether tenant access should be blocked — the single place that question is answered. */
    public boolean blocksAccess() {
        return this == SUSPENDED;
    }
}
