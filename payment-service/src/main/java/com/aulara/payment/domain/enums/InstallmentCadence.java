package com.aulara.payment.domain.enums;

import java.time.LocalDate;

/** How far apart a plan's installments fall due (Phase 19). */
public enum InstallmentCadence {
    WEEKLY {
        @Override
        public LocalDate advance(LocalDate from, int steps) {
            return from.plusWeeks(steps);
        }
    },
    MONTHLY {
        @Override
        public LocalDate advance(LocalDate from, int steps) {
            return from.plusMonths(steps);
        }
    };

    /** The due date of installment {@code steps} intervals after the first (step 0 = the first). */
    public abstract LocalDate advance(LocalDate from, int steps);
}
