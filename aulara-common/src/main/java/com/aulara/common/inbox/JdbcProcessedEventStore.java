package com.aulara.common.inbox;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.UUID;

/**
 * JDBC {@link ProcessedEventStore}: an insert into {@code processed_events} guarded by the
 * {@code UNIQUE(consumer, event_id)} constraint. The database — not application logic — is the
 * arbiter of "seen already", so it is correct under concurrent redelivery to competing consumers.
 *
 * <p>Each relational service creates the table via its own Flyway migration when it adopts the
 * inbox (Phase 11); the expected shape is:
 * <pre>
 *   CREATE TABLE processed_events (
 *       consumer        VARCHAR(120) NOT NULL,
 *       event_id        UUID         NOT NULL,
 *       organization_id BIGINT,
 *       processed_at    TIMESTAMP    NOT NULL DEFAULT now(),
 *       CONSTRAINT uq_processed_events UNIQUE (consumer, event_id)
 *   );
 * </pre>
 */
public class JdbcProcessedEventStore implements ProcessedEventStore {

    private static final String INSERT =
            "INSERT INTO processed_events (consumer, event_id, organization_id) VALUES (?, ?, ?)";

    private final JdbcTemplate jdbcTemplate;
    private final MeterRegistry meters;

    public JdbcProcessedEventStore(DataSource dataSource) {
        this(new JdbcTemplate(dataSource), null);
    }

    public JdbcProcessedEventStore(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, null);
    }

    /**
     * With a {@link MeterRegistry}, every suppressed redelivery bumps
     * {@code aulara.events.duplicate.suppressed{consumer}} — the "is the network flapping / are we
     * getting duplicate deliveries?" signal (Phase 27 PR-C). Passing {@code null} keeps it a no-op.
     */
    public JdbcProcessedEventStore(DataSource dataSource, MeterRegistry meters) {
        this(new JdbcTemplate(dataSource), meters);
    }

    public JdbcProcessedEventStore(JdbcTemplate jdbcTemplate, MeterRegistry meters) {
        this.jdbcTemplate = jdbcTemplate;
        this.meters = meters;
    }

    @Override
    public boolean markProcessed(String consumer, UUID eventId, Long organizationId) {
        try {
            jdbcTemplate.update(INSERT, consumer, eventId, organizationId);
            return true;
        } catch (DuplicateKeyException alreadyProcessed) {
            if (meters != null) {
                meters.counter("aulara.events.duplicate.suppressed", "consumer", consumer).increment();
            }
            return false;
        }
    }
}
