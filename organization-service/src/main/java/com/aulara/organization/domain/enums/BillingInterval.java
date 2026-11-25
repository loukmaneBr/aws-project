package com.aulara.organization.domain.enums;

import java.time.LocalDate;

/**
 * How often a centre is billed for its Aulara subscription (Phase G). ANNUAL is the default cadence;
 * MONTHLY stays available per subscription. The interval decides which band price an invoice uses
 * (monthly vs annual) and how far a paid term rolls.
 */
public enum BillingInterval {
    MONTHLY,
    ANNUAL;

    /**
     * The inclusive end date of a term that starts on {@code start}: one interval later, minus a day.
     * A one-year term from 2026-01-01 ends 2026-12-31; the next starts 2027-01-01.
     */
    public LocalDate periodEndFrom(LocalDate start) {
        return switch (this) {
            case MONTHLY -> start.plusMonths(1).minusDays(1);
            case ANNUAL -> start.plusYears(1).minusDays(1);
        };
    }
}
