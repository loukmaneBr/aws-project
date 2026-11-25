package com.aulara.subscription.domain.enums;

/** Derived, never client-writable (spec §4.2). EXPIRED is terminal. */
public enum SubscriptionStatus {
    ACTIVE,
    EXPIRING_SOON,
    EXPIRED
}
