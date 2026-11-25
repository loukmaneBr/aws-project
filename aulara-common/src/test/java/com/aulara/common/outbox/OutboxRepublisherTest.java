package com.aulara.common.outbox;

import com.aulara.common.event.PaymentRecordedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the republisher's core contract against a real (in-memory) outbox and a fake broker: a
 * confirmed publish marks the row SENT, while an unconfirmed one (nack, or a broker that is simply
 * unreachable) leaves the row PENDING with its attempt bumped — the retain-and-retry that makes a
 * broker outage lossless. Also proves the cleanup purges only old SENT rows.
 */
@Tag("failure-mode") // broker-unreachable retain-and-retry (Phase 29 resilience pack)
class OutboxRepublisherTest {

    private DataSource dataSource;
    private JdbcTemplate jdbc;
    private final tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();

    @BeforeEach
    void setUp() {
        dataSource = new DriverManagerDataSource("jdbc:h2:mem:outbox_test;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS outbox_events");
        jdbc.execute("""
                CREATE TABLE outbox_events (
                    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
                    event_id        UUID         NOT NULL,
                    event_type      VARCHAR(255) NOT NULL,
                    routing_key     VARCHAR(120) NOT NULL,
                    payload         TEXT         NOT NULL,
                    correlation_id  VARCHAR(64),
                    organization_id BIGINT,
                    status          VARCHAR(12)  NOT NULL DEFAULT 'PENDING',
                    attempts        INT          NOT NULL DEFAULT 0,
                    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
                    sent_at         TIMESTAMP
                )""");
    }

    private PaymentRecordedEvent sampleEvent() {
        return new PaymentRecordedEvent(UUID.randomUUID(), Instant.now(), 1L, "corr-1", 1,
                7L, 40L, 20L, new BigDecimal("150.00"), "CASH", LocalDate.of(2026, 7, 8), List.of(11L));
    }

    private String statusOf(UUID eventId) {
        return jdbc.queryForObject("SELECT status FROM outbox_events WHERE event_id = ?", String.class, eventId);
    }

    private int attemptsOf(UUID eventId) {
        return jdbc.queryForObject("SELECT attempts FROM outbox_events WHERE event_id = ?", Integer.class, eventId);
    }

    @Test
    void confirmedPublishMarksTheRowSentAndEmitsTheEvent() {
        PaymentRecordedEvent event = sampleEvent();
        new OutboxPublisher(jdbc, mapper).publish("payment.recorded", event);

        FakeRabbit rabbit = new FakeRabbit(true);
        new OutboxRepublisher(jdbc, rabbit, mapper, 100, 1000, 10).drain();

        assertThat(statusOf(event.eventId())).isEqualTo("SENT");
        assertThat(rabbit.sent).singleElement().isInstanceOf(PaymentRecordedEvent.class);
        assertThat(((PaymentRecordedEvent) rabbit.sent.get(0)).eventId()).isEqualTo(event.eventId());
    }

    @Test
    void nackedPublishLeavesTheRowPendingForRetry() {
        PaymentRecordedEvent event = sampleEvent();
        new OutboxPublisher(jdbc, mapper).publish("payment.recorded", event);

        new OutboxRepublisher(jdbc, new FakeRabbit(false), mapper, 100, 1000, 10).drain();

        assertThat(statusOf(event.eventId())).isEqualTo("PENDING");
        assertThat(attemptsOf(event.eventId())).isEqualTo(1);
    }

    @Test
    void unreachableBrokerLeavesTheRowPendingForRetry() {
        PaymentRecordedEvent event = sampleEvent();
        new OutboxPublisher(jdbc, mapper).publish("payment.recorded", event);

        // A broker that throws on send (down / connection lost): nothing is marked SENT.
        new OutboxRepublisher(jdbc, new FakeRabbit(null), mapper, 100, 1000, 10).drain();

        assertThat(statusOf(event.eventId())).isEqualTo("PENDING");
        assertThat(attemptsOf(event.eventId())).isEqualTo(1);

        // Recovery: the same row now confirms and is delivered exactly once.
        new OutboxRepublisher(jdbc, new FakeRabbit(true), mapper, 100, 1000, 10).drain();
        assertThat(statusOf(event.eventId())).isEqualTo("SENT");
    }

    @Test
    void aPermanentlyFailingRowIsParkedFailedAfterMaxAttempts() {
        PaymentRecordedEvent event = sampleEvent();
        new OutboxPublisher(jdbc, mapper).publish("payment.recorded", event);

        // A broker that always nacks; cap retries at 2 (M6).
        OutboxRepublisher republisher = new OutboxRepublisher(jdbc, new FakeRabbit(false), mapper, 100, 1000, 2);

        republisher.drain(); // attempt 1
        assertThat(statusOf(event.eventId())).isEqualTo("PENDING");
        assertThat(attemptsOf(event.eventId())).isEqualTo(1);

        republisher.drain(); // attempt 2 -> exhausted -> parked FAILED
        assertThat(statusOf(event.eventId())).isEqualTo("FAILED");
        assertThat(attemptsOf(event.eventId())).isEqualTo(2);

        republisher.drain(); // parked rows are no longer selected
        assertThat(attemptsOf(event.eventId())).as("a parked row is not retried again").isEqualTo(2);
    }

    @Test
    void cleanupPurgesOnlyOldSentRows() {
        // An old SENT row, a recent SENT row, and a PENDING row.
        jdbc.update("""
                INSERT INTO outbox_events (event_id, event_type, routing_key, payload, status, sent_at)
                VALUES (?, 'T', 'rk', '{}', 'SENT', ?)""",
                UUID.randomUUID(), java.sql.Timestamp.from(Instant.now().minus(30, java.time.temporal.ChronoUnit.DAYS)));
        jdbc.update("""
                INSERT INTO outbox_events (event_id, event_type, routing_key, payload, status, sent_at)
                VALUES (?, 'T', 'rk', '{}', 'SENT', now())""", UUID.randomUUID());
        jdbc.update("""
                INSERT INTO outbox_events (event_id, event_type, routing_key, payload, status)
                VALUES (?, 'T', 'rk', '{}', 'PENDING')""", UUID.randomUUID());

        new OutboxCleanup(jdbc, 7).purge();

        Integer remaining = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(remaining).as("old SENT purged; recent SENT and PENDING retained").isEqualTo(2);
    }

    /** A RabbitTemplate whose send is intercepted: it records the payload and completes the confirm. */
    private static final class FakeRabbit extends RabbitTemplate {
        private final List<Object> sent = new ArrayList<>();
        private final Boolean ackOrThrow; // true=ack, false=nack, null=throw

        private FakeRabbit(Boolean ackOrThrow) {
            this.ackOrThrow = ackOrThrow;
        }

        @Override
        public void convertAndSend(String exchange, String routingKey, Object object,
                                   CorrelationData correlationData) {
            if (ackOrThrow == null) {
                throw new org.springframework.amqp.AmqpException("broker unreachable");
            }
            sent.add(object);
            correlationData.getFuture().complete(new CorrelationData.Confirm(ackOrThrow, ackOrThrow ? null : "nacked"));
        }
    }
}
