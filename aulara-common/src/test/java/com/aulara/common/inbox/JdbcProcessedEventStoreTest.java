package com.aulara.common.inbox;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the inbox's core guarantee against a real (in-memory) database: the first claim of an
 * {@code (consumer, eventId)} pair succeeds and any redelivery is recognized and skipped — the
 * unique constraint, not application logic, is the arbiter.
 */
class JdbcProcessedEventStoreTest {

    private DataSource dataSource;
    private JdbcProcessedEventStore store;

    @BeforeEach
    void setUp() {
        dataSource = new DriverManagerDataSource("jdbc:h2:mem:inbox_test;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS processed_events");
        jdbc.execute("""
                CREATE TABLE processed_events (
                    consumer        VARCHAR(120) NOT NULL,
                    event_id        UUID         NOT NULL,
                    organization_id BIGINT,
                    processed_at    TIMESTAMP    NOT NULL DEFAULT now(),
                    CONSTRAINT uq_processed_events UNIQUE (consumer, event_id)
                )""");
        store = new JdbcProcessedEventStore(dataSource);
    }

    @Test
    void firstClaimSucceedsRedeliverySkips() {
        UUID eventId = UUID.randomUUID();
        assertThat(store.markProcessed("subscription-deduction", eventId, 1L)).isTrue();
        assertThat(store.markProcessed("subscription-deduction", eventId, 1L)).isFalse();
        assertThat(store.markProcessed("subscription-deduction", eventId, 1L)).isFalse();

        Integer rows = new JdbcTemplate(dataSource).queryForObject(
                "SELECT count(*) FROM processed_events WHERE consumer = ? AND event_id = ?",
                Integer.class, "subscription-deduction", eventId);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void differentConsumersProcessTheSameEventIndependently() {
        UUID eventId = UUID.randomUUID();
        assertThat(store.markProcessed("subscription-deduction", eventId, 1L)).isTrue();
        assertThat(store.markProcessed("notification-fanout", eventId, 1L)).isTrue();
    }
}
