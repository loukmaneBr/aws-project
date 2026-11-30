package com.aulara.common.outbox;

import com.aulara.common.event.PaymentRecordedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Replica safety of the outbox drainer on real PostgreSQL: two republishers (= two pods of the same
 * service) drain the same table at the same time. With the claiming transaction and
 * {@code FOR UPDATE SKIP LOCKED}, every event must be published exactly once — no row is picked by both.
 */
@Testcontainers
@Tag("failure-mode")
class OutboxReplicaConcurrencyTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    private JdbcTemplate jdbc;
    private final tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();

    @BeforeEach
    void setUp() throws Exception {
        SimpleDriverDataSource ds = new SimpleDriverDataSource(new org.postgresql.Driver(),
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("DROP TABLE IF EXISTS outbox_events");
        // Same DDL as the services' Flyway migration (e.g. organization-service V3__outbox.sql).
        jdbc.execute("""
                CREATE TABLE outbox_events (
                    id              BIGSERIAL    PRIMARY KEY,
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

    @Test
    void twoConcurrentDrainersPublishEachEventExactlyOnce() throws Exception {
        int events = 300;
        OutboxPublisher publisher = new OutboxPublisher(jdbc, mapper);
        for (int i = 0; i < events; i++) {
            publisher.publish("payment.recorded", new PaymentRecordedEvent(UUID.randomUUID(), Instant.now(), 1L,
                    "corr", 1, 7L, 40L, 20L, new BigDecimal("1.00"), "CASH", LocalDate.of(2026, 7, 8), List.of(11L)));
        }

        Map<UUID, AtomicInteger> publishCount = new ConcurrentHashMap<>();
        // Small batches + a slow broker confirm widen the race window between the two replicas.
        OutboxRepublisher replicaA = new OutboxRepublisher(jdbc, new SlowRabbit(publishCount), mapper, 10, 5000, 10);
        OutboxRepublisher replicaB = new OutboxRepublisher(jdbc, new SlowRabbit(publishCount), mapper, 10, 5000, 10);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        for (OutboxRepublisher replica : List.of(replicaA, replicaB)) {
            pool.submit(() -> {
                start.await();
                for (int pass = 0; pass < 40 && pendingRows() > 0; pass++) {
                    replica.drain();
                }
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(2, TimeUnit.MINUTES)).isTrue();

        assertThat(pendingRows()).as("everything drained").isZero();
        assertThat(publishCount).hasSize(events);
        assertThat(publishCount.values()).as("no event published twice").allMatch(c -> c.get() == 1);
    }

    private int pendingRows() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE status = 'PENDING'", Integer.class);
    }

    /** Fake broker: counts publishes per event id and acks after a short delay (like a real confirm). */
    private static final class SlowRabbit extends RabbitTemplate {
        private final Map<UUID, AtomicInteger> counts;

        private SlowRabbit(Map<UUID, AtomicInteger> counts) {
            this.counts = counts;
        }

        @Override
        public void convertAndSend(String exchange, String routingKey, Object object, CorrelationData cd) {
            counts.computeIfAbsent(((PaymentRecordedEvent) object).eventId(), k -> new AtomicInteger()).incrementAndGet();
            new Thread(() -> {
                try {
                    Thread.sleep(5);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                cd.getFuture().complete(new CorrelationData.Confirm(true, null));
            }).start();
        }
    }
}
