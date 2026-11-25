package com.aulara.payment.domain.enums;

/** What a charge is for (Phase 19). {@code PACK} coexists with subscription-service lesson packs by design. */
public enum ChargeType {
    REGISTRATION,
    TUITION,
    PACK,
    OTHER
}
