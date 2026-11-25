package com.aulara.subscription.service;

import com.aulara.subscription.domain.entity.Subscription;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.domain.enums.SubscriptionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure derivation rules (plan v2 decision 3): thresholds 3 days / 2 sessions left. */
class SubscriptionLifecycleTest {

    // statusFor is pure: it takes "today" as a parameter and never touches the publisher, user gateway or OrgTime.
    private final SubscriptionLifecycle lifecycle = new SubscriptionLifecycle(null, null, null, 3, 2);

    private final LocalDate today = LocalDate.of(2026, 7, 10);

    private Subscription plan(int total, int used, LocalDate start, LocalDate end) {
        Subscription s = new Subscription(1L, 1L, 1L, SubscriptionType.PACK, total, start, end, new BigDecimal("100.00"));
        for (int i = 0; i < used; i++) {
            s.consumeOneSession();
        }
        return s;
    }

    @Test
    void healthyPlanIsActive() {
        var s = plan(10, 3, today.minusDays(10), today.plusDays(30));
        assertThat(lifecycle.statusFor(s, today)).isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void endDateWithinThreeDaysIsExpiringSoon() {
        var s = plan(10, 3, today.minusDays(27), today.plusDays(3));
        assertThat(lifecycle.statusFor(s, today)).isEqualTo(SubscriptionStatus.EXPIRING_SOON);
    }

    @Test
    void twoSessionsLeftIsExpiringSoon() {
        var s = plan(10, 8, today.minusDays(5), today.plusDays(30));
        assertThat(lifecycle.statusFor(s, today)).isEqualTo(SubscriptionStatus.EXPIRING_SOON);
    }

    @Test
    void usageExhaustionIsExpired() {
        var s = plan(10, 10, today.minusDays(5), today.plusDays(30));
        assertThat(lifecycle.statusFor(s, today)).isEqualTo(SubscriptionStatus.EXPIRED);
    }

    @Test
    void pastEndDateIsExpiredEvenWithSessionsLeft() {
        var s = plan(10, 1, today.minusDays(40), today.minusDays(1));
        assertThat(lifecycle.statusFor(s, today)).isEqualTo(SubscriptionStatus.EXPIRED);
    }

    @Test
    void endDateTodayIsExpiringSoonNotExpired() {
        var s = plan(10, 0, today.minusDays(30), today);
        assertThat(lifecycle.statusFor(s, today)).isEqualTo(SubscriptionStatus.EXPIRING_SOON);
    }

    // ---- MONTHLY: time-based, no session count (Phase D) ------------------------------------

    private Subscription monthly(LocalDate start, LocalDate end) {
        return new Subscription(1L, 1L, 1L, SubscriptionType.MONTHLY, null, start, end, new BigDecimal("200.00"));
    }

    @Test
    void monthlyExpiresOnlyByDateNotBySessionCount() {
        // MONTHLY carries no session total; only the date window matters, so an in-window plan is ACTIVE.
        assertThat(lifecycle.statusFor(monthly(today.minusDays(10), today.plusDays(20)), today))
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void monthlyPastEndDateIsExpired() {
        assertThat(lifecycle.statusFor(monthly(today.minusDays(40), today.minusDays(1)), today))
                .isEqualTo(SubscriptionStatus.EXPIRED);
    }

    @Test
    void monthlyEndingWithinThreeDaysIsExpiringSoon() {
        assertThat(lifecycle.statusFor(monthly(today.minusDays(27), today.plusDays(2)), today))
                .isEqualTo(SubscriptionStatus.EXPIRING_SOON);
    }
}
