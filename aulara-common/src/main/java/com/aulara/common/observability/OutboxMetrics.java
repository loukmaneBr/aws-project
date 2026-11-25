package com.aulara.common.observability;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Answers <i>"are money/entitlement events stuck?"</i> (BUILD_PLAN_V3 Phase 27 PR-C). Two gauges over
 * the transactional outbox: how many rows are still {@code PENDING}, and the age in seconds of the
 * oldest PENDING row. Healthy is both near zero; a climbing oldest-age is the drainer failing to reach
 * the broker — the exact condition the outbox makes survivable, and the one worth paging on before a
 * bill goes out late. Registered by each outbox-adopting service (subscription, payment, organization).
 */
public class OutboxMetrics {

    private final JdbcTemplate jdbc;

    public OutboxMetrics(DataSource dataSource, MeterRegistry meters) {
        this.jdbc = new JdbcTemplate(dataSource);
        Gauge.builder("aulara.outbox.pending", this, OutboxMetrics::pendingCount)
                .description("Outbox rows awaiting delivery to the broker")
                .register(meters);
        Gauge.builder("aulara.outbox.oldest.age.seconds", this, OutboxMetrics::oldestPendingAgeSeconds)
                .baseUnit("seconds")
                .description("Age of the oldest undelivered outbox row")
                .register(meters);
        Gauge.builder("aulara.outbox.failed", this, OutboxMetrics::failedCount)
                .description("Outbox rows parked as FAILED after exhausting retries (M6) — need operator replay")
                .register(meters);
    }

    double pendingCount() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE status = 'PENDING'", Long.class);
        return n == null ? 0 : n;
    }

    double oldestPendingAgeSeconds() {
        Double seconds = jdbc.queryForObject(
                "SELECT COALESCE(EXTRACT(EPOCH FROM now() - min(created_at)), 0) "
                        + "FROM outbox_events WHERE status = 'PENDING'", Double.class);
        return seconds == null ? 0 : seconds;
    }

    double failedCount() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE status = 'FAILED'", Long.class);
        return n == null ? 0 : n;
    }
}
