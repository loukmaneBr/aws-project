package com.aulara.user.exception;

/**
 * Login or refresh refused because the tenant's Aulara subscription is locked — a lapsed free trial or
 * an unpaid renewal that reached {@code PAST_DUE} (Phase H). Distinct from the generic credentials 401:
 * a caller who reaches this has already authenticated, so telling their own centre to settle the invoice
 * is help, not an information leak. Mapped to {@code 403 subscription_locked}.
 */
public class SubscriptionLockedException extends RuntimeException {

    public SubscriptionLockedException() {
        super("This organization's subscription is locked; settle the outstanding invoice to reactivate access.");
    }
}
