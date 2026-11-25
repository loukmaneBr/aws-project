package com.aulara.common.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Retention for the outbox: once a row is {@code SENT} it is only kept for auditing, so a small
 * scheduled job deletes SENT rows past the retention window (default 7 days), keeping the table — and
 * the {@code (status, created_at)} index the drainer scans — small. PENDING rows are never touched.
 */
public class OutboxCleanup {

    private static final Logger log = LoggerFactory.getLogger(OutboxCleanup.class);

    private static final String PURGE =
            "DELETE FROM outbox_events WHERE status = 'SENT' AND sent_at < ?";

    private final JdbcTemplate jdbc;
    private final int retentionDays;

    public OutboxCleanup(JdbcTemplate jdbc, int retentionDays) {
        this.jdbc = jdbc;
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "${aulara.outbox.purge-cron:0 30 3 * * *}")
    public void purge() {
        Timestamp cutoff = Timestamp.from(Instant.now().minus(retentionDays, ChronoUnit.DAYS));
        int removed = jdbc.update(PURGE, cutoff);
        if (removed > 0) {
            log.info("outbox purge: removed {} SENT rows older than {} days", removed, retentionDays);
        }
    }
}
