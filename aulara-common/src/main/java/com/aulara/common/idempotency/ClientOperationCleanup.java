package com.aulara.common.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Retention for the op-id dedupe table: a scheduled job deletes {@code client_operations} older than
 * the retention window (default 30 days — comfortably past the correction window a replay could still
 * reference). Keeps the table and its unique index small. A replay after the window is treated as a
 * fresh operation, which is safe because the original side effect long since settled.
 */
public class ClientOperationCleanup {

    private static final Logger log = LoggerFactory.getLogger(ClientOperationCleanup.class);

    private static final String PURGE = "DELETE FROM client_operations WHERE created_at < ?";

    private final JdbcTemplate jdbc;
    private final int retentionDays;

    public ClientOperationCleanup(JdbcTemplate jdbc, int retentionDays) {
        this.jdbc = jdbc;
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "${aulara.idempotency.purge-cron:0 45 3 * * *}")
    public void purge() {
        Timestamp cutoff = Timestamp.from(Instant.now().minus(retentionDays, ChronoUnit.DAYS));
        int removed = jdbc.update(PURGE, cutoff);
        if (removed > 0) {
            log.info("client-operations purge: removed {} rows older than {} days", removed, retentionDays);
        }
    }
}
