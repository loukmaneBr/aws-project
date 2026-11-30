package com.aulara.organization.service;

import com.aulara.common.observability.JobRunRecorder;
import com.aulara.organization.config.SignupProperties;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Nightly sweep of never-activated signups (Phase 25): shells that were created but never verified
 * within the horizon are purged, so 10k scripted junk signups leave no residue. Real offboarding of
 * live tenants is Phase 26 — this only ever touches empty PENDING shells.
 */
@Component
public class NeverActivatedPurgeJob {

    private final SignupService signup;
    private final SignupProperties properties;
    private final JobRunRecorder jobRuns;

    public NeverActivatedPurgeJob(SignupService signup, SignupProperties properties, JobRunRecorder jobRuns) {
        this.signup = signup;
        this.properties = properties;
        this.jobRuns = jobRuns;
    }

    @Scheduled(cron = "${aulara.signup.purge-cron:0 30 3 * * *}")
    @SchedulerLock(name = "organization.never-activated-purge", lockAtLeastFor = "PT5M")
    public void purge() {
        jobRuns.record("never-activated-purge", JobRunRecorder.SCOPE_ALL,
                () -> run(LocalDateTime.now()));
    }

    /** Visible for testing so a sweep can run against a pinned clock. */
    public int run(LocalDateTime now) {
        return signup.purgeNeverActivated(now.minusDays(properties.getPurgeAfterDays()));
    }
}
