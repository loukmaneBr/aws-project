package com.aulara.notification.messaging;

import com.aulara.common.event.DomainEvent;
import com.aulara.common.security.TenantContext;
import com.aulara.notification.inbox.MongoProcessedEventStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M5 — the inbox marker is recorded only <b>after</b> a successful fan-out, so a thrown handler is left
 * unmarked and RabbitMQ retry/DLQ can redeliver it (claim-first previously committed the marker before
 * the fan-out, silently dropping a failed notification). Covers happy path, failure, retry recovery,
 * duplicate suppression, and the legacy no-eventId path.
 */
class NotificationEventConsumersInboxTest {

    /** In-memory inbox: markProcessed records, isProcessed reads; no Mongo. */
    private static final class FakeInbox extends MongoProcessedEventStore {
        private final Set<String> processed = new HashSet<>();

        private FakeInbox() {
            super(null);
        }

        @Override
        public boolean isProcessed(String consumer, UUID eventId) {
            return processed.contains(consumer + ":" + eventId);
        }

        @Override
        public boolean markProcessed(String consumer, UUID eventId, Long organizationId) {
            return processed.add(consumer + ":" + eventId);
        }

        boolean contains(String consumer, UUID eventId) {
            return processed.contains(consumer + ":" + eventId);
        }
    }

    private record TestEvent(UUID eventId, Long organizationId) implements DomainEvent {
        @Override
        public Instant occurredAt() {
            return Instant.now();
        }

        @Override
        public String correlationId() {
            return null;
        }

        @Override
        public Integer eventVersion() {
            return 2;
        }
    }

    private static final String CONSUMER = "notification-service.events";

    private FakeInbox inbox;
    private NotificationEventConsumers consumers;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        inbox = new FakeInbox();
        org.springframework.core.env.StandardEnvironment env = new org.springframework.core.env.StandardEnvironment();
        env.setActiveProfiles("test");
        consumers = new NotificationEventConsumers(null, null, inbox,
                new com.aulara.common.security.TenantFallbackPolicy(env, 1L));
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    @Test
    void successfulFanOutIsMarkedProcessed() {
        TestEvent event = new TestEvent(UUID.randomUUID(), 7L);
        AtomicInteger runs = new AtomicInteger();

        consumers.consume(event, runs::incrementAndGet);

        assertThat(runs.get()).isEqualTo(1);
        assertThat(inbox.contains(CONSUMER, event.eventId())).isTrue();
    }

    @Test
    void aThrownFanOutIsNotMarkedSoItCanBeRedelivered() {
        TestEvent event = new TestEvent(UUID.randomUUID(), 7L);

        assertThatThrownBy(() -> consumers.consume(event, () -> {
            throw new RuntimeException("user-service blip during fan-out");
        })).isInstanceOf(RuntimeException.class);

        // The failure propagates to the listener (so RabbitMQ retries) and the event stays UNMARKED.
        assertThat(inbox.contains(CONSUMER, event.eventId())).isFalse();
    }

    @Test
    void redeliveryAfterAFailureIsReprocessedThenMarked() {
        TestEvent event = new TestEvent(UUID.randomUUID(), 7L);
        AtomicInteger runs = new AtomicInteger();

        // First delivery fails mid-fan-out.
        assertThatThrownBy(() -> consumers.consume(event, () -> {
            runs.incrementAndGet();
            throw new RuntimeException("transient");
        })).isInstanceOf(RuntimeException.class);
        assertThat(inbox.contains(CONSUMER, event.eventId())).isFalse();

        // Redelivery of the same event now succeeds and is marked.
        consumers.consume(event, runs::incrementAndGet);
        assertThat(runs.get()).isEqualTo(2);
        assertThat(inbox.contains(CONSUMER, event.eventId())).isTrue();
    }

    @Test
    void anAlreadyProcessedEventIsSkipped() {
        TestEvent event = new TestEvent(UUID.randomUUID(), 7L);
        inbox.markProcessed(CONSUMER, event.eventId(), 7L); // seen already
        AtomicInteger runs = new AtomicInteger();

        consumers.consume(event, runs::incrementAndGet);

        assertThat(runs.get()).as("duplicate delivery does not re-run the fan-out").isZero();
    }

    @Test
    void legacyEventWithoutIdRunsWithoutDedupe() {
        TestEvent legacy = new TestEvent(null, 7L);
        AtomicInteger runs = new AtomicInteger();

        consumers.consume(legacy, runs::incrementAndGet);
        consumers.consume(legacy, runs::incrementAndGet); // no eventId -> no dedupe, runs each time

        assertThat(runs.get()).isEqualTo(2);
    }
}
