package com.aulara.subscription.messaging;

import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * M2 — proves the attendance consumer runs its DB work under the event's org, so RLS (the second
 * isolation lock) scopes this otherwise context-free async path. The capturing inbox is the handler's
 * first DB touch, so the tenant captured there is the scope every subsequent read/write borrows; the
 * handler must also clear it afterwards so a pooled connection never carries the scope into the next job.
 */
class AttendanceEventConsumerTenantScopeTest {

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    /** Captures the tenant in scope at the first DB access, then short-circuits the handler. */
    private record CapturingInbox(AtomicReference<Long> seen) implements ProcessedEventStore {
        @Override
        public boolean markProcessed(String consumer, UUID eventId, Long organizationId) {
            seen.set(TenantContext.orgIdOrNull());
            return false; // "already processed" -> handler returns right after this first DB touch
        }
    }

    private AttendanceMarkedEvent presentEvent(Long organizationId) {
        return new AttendanceMarkedEvent(UUID.randomUUID(), Instant.now(), organizationId, null, 2,
                100L, 7L, 20L, List.of(), "PRESENT");
    }

    /** A dev/test-relaxed fallback: a missing org resolves to the default (org 1), as in local/test runs. */
    private static TenantFallbackPolicy relaxedFallback() {
        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("test");
        return new TenantFallbackPolicy(env, 1L);
    }

    @Test
    void scopesDbWorkToTheEventsOrgAndClearsAfter() {
        AtomicReference<Long> seen = new AtomicReference<>();
        AttendanceEventConsumer consumer =
                new AttendanceEventConsumer(null, null, null, new CapturingInbox(seen), null, null, relaxedFallback());

        consumer.handle(presentEvent(42L));

        assertThat(seen.get()).as("DB work runs under the event's org").isEqualTo(42L);
        assertThat(TenantContext.orgIdOrNull()).as("scope cleared after handling").isNull();
    }

    @Test
    void legacyEventWithoutOrgFallsBackToOrgOneAndStillScopes() {
        AtomicReference<Long> seen = new AtomicReference<>();
        AttendanceEventConsumer consumer =
                new AttendanceEventConsumer(null, null, null, new CapturingInbox(seen), null, null, relaxedFallback());

        consumer.handle(presentEvent(null)); // no envelope org -> documented default-org fallback

        assertThat(seen.get()).isEqualTo(1L);
        assertThat(TenantContext.orgIdOrNull()).isNull();
    }
}
