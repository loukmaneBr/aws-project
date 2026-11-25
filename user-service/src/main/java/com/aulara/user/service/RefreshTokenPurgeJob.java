package com.aulara.user.service;

import com.aulara.common.observability.JobRunRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Nightly retention for {@code refresh_tokens} (Phase 14). An expired row carries no authority — it is
 * refused on presentation regardless — so it is deleted once a grace period past expiry has passed,
 * keeping the table and its indexes small.
 */
@Component
public class RefreshTokenPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenPurgeJob.class);

    private final RefreshTokenService refreshTokens;
    private final JobRunRecorder jobRuns;
    private final Duration grace;

    public RefreshTokenPurgeJob(RefreshTokenService refreshTokens, JobRunRecorder jobRuns,
                                @Value("${aulara.security.refresh.purge-grace-days:7}") int graceDays) {
        this.refreshTokens = refreshTokens;
        this.jobRuns = jobRuns;
        this.grace = Duration.ofDays(graceDays);
    }

    @Scheduled(cron = "${aulara.security.refresh.purge-cron:0 30 3 * * *}")
    public void purge() {
        jobRuns.record("refresh-token-purge", () -> {
            int removed = refreshTokens.purgeExpiredBefore(Instant.now().minus(grace));
            if (removed > 0) {
                log.info("auth: purged {} refresh tokens expired more than {} days ago", removed, grace.toDays());
            }
        });
    }
}
