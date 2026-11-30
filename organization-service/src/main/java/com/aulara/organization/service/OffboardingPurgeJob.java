package com.aulara.organization.service;

import com.aulara.common.observability.JobRunRecorder;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Nightly offboarding purge (Phase 26): ARCHIVED orgs whose retention window has elapsed are erased
 * across every service and locally, each attested. Run-logged and resumable — a service failure on
 * one org leaves it ARCHIVED for the next sweep.
 */
@Component
public class OffboardingPurgeJob {

    private final OffboardingService offboarding;
    private final JobRunRecorder jobRuns;

    public OffboardingPurgeJob(OffboardingService offboarding, JobRunRecorder jobRuns) {
        this.offboarding = offboarding;
        this.jobRuns = jobRuns;
    }

    @Scheduled(cron = "${aulara.offboarding.purge-cron:0 45 3 * * *}")
    @SchedulerLock(name = "organization.offboarding-purge", lockAtLeastFor = "PT5M")
    public void sweep() {
        jobRuns.record("offboarding-purge", JobRunRecorder.SCOPE_ALL, () -> run(LocalDateTime.now()));
    }

    /** Visible for testing so a sweep can run against a pinned clock. */
    public int run(LocalDateTime now) {
        return offboarding.purgeDueArchived(now);
    }
}
