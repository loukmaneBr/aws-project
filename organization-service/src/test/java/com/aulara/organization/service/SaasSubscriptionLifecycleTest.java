package com.aulara.organization.service;

import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The derivation table for commercial status. Pure function, no infrastructure — the revenue domain's
 * rules should be readable and checkable without a database.
 *
 * <p>The headline property: <b>nothing here ever returns SUSPENDED</b>. Time cannot cut a centre off
 * from its own data; only a person can.
 */
class SaasSubscriptionLifecycleTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 8, 6);

    private SaasSubscription subscription(SaasSubscriptionStatus status, LocalDate trialEnds) {
        return new SaasSubscription(1L, 1L, status, TODAY.minusDays(30), trialEnds,
                com.aulara.organization.domain.enums.BillingInterval.ANNUAL);
    }

    @Test
    void aTrialRunsThroughItsEndDate() {
        // On the last day the trial is still live — a centre gets the whole day it was promised.
        assertThat(SaasSubscriptionLifecycle.statusFor(
                subscription(SaasSubscriptionStatus.TRIALING, TODAY), TODAY))
                .isEqualTo(SaasSubscriptionStatus.TRIALING);

        assertThat(SaasSubscriptionLifecycle.statusFor(
                subscription(SaasSubscriptionStatus.TRIALING, TODAY.plusDays(5)), TODAY))
                .isEqualTo(SaasSubscriptionStatus.TRIALING);
    }

    @Test
    void aLapsedTrialBecomesPastDueAndNeverSuspended() {
        assertThat(SaasSubscriptionLifecycle.statusFor(
                subscription(SaasSubscriptionStatus.TRIALING, TODAY.minusDays(1)), TODAY))
                .isEqualTo(SaasSubscriptionStatus.PAST_DUE);
    }

    @Test
    void aTrialWithoutAnEndDateNeverLapsesOnItsOwn() {
        assertThat(SaasSubscriptionLifecycle.statusFor(
                subscription(SaasSubscriptionStatus.TRIALING, null), TODAY))
                .isEqualTo(SaasSubscriptionStatus.TRIALING);
    }

    @Test
    void deliberateAndTerminalStatesAreNeverOverriddenByTime() {
        // These are decisions, not states of the calendar: the sweep must leave them exactly alone.
        for (SaasSubscriptionStatus status : new SaasSubscriptionStatus[]{
                SaasSubscriptionStatus.SUSPENDED, SaasSubscriptionStatus.CANCELLED,
                SaasSubscriptionStatus.PAST_DUE, SaasSubscriptionStatus.ACTIVE}) {
            assertThat(SaasSubscriptionLifecycle.statusFor(subscription(status, TODAY.minusDays(90)), TODAY))
                    .as("%s must be untouched by the passage of time", status)
                    .isEqualTo(status);
        }
    }

    @Test
    void suspensionIsTheOnlyStatusThatBlocksAccess() {
        assertThat(SaasSubscriptionStatus.SUSPENDED.blocksAccess()).isTrue();
        for (SaasSubscriptionStatus status : new SaasSubscriptionStatus[]{
                SaasSubscriptionStatus.TRIALING, SaasSubscriptionStatus.ACTIVE,
                SaasSubscriptionStatus.PAST_DUE}) {
            assertThat(status.blocksAccess())
                    .as("%s must not lock a centre out of its own operational data", status)
                    .isFalse();
        }
    }
}
