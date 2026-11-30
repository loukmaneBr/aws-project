package com.aulara.organization.service;

import com.aulara.common.observability.JobRunRecorder;
import com.aulara.organization.client.CourseUsageClient;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.OptionalLong;

/**
 * Nightly usage reconciliation (Phase 18): the counter maintained from the enrollment stream is
 * advisory-fast but can drift (a lost publish-in-path event); this job makes it correct again by
 * overwriting it with course-service's authoritative count and logging any delta.
 *
 * <p>The drift delta should trend to zero — a persistently non-zero delta is an integrity signal worth
 * investigating, which is exactly why it is logged rather than silently corrected. Each org is
 * independent; one unreachable count skips that org, not the run.
 */
@Component
public class UsageReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(UsageReconciliationJob.class);

    private final SaasSubscriptionRepository subscriptions;
    private final CourseUsageClient courseUsage;
    private final OrgUsageService usage;
    private final JobRunRecorder jobRuns;

    public UsageReconciliationJob(SaasSubscriptionRepository subscriptions, CourseUsageClient courseUsage,
                                  OrgUsageService usage, JobRunRecorder jobRuns) {
        this.subscriptions = subscriptions;
        this.courseUsage = courseUsage;
        this.usage = usage;
        this.jobRuns = jobRuns;
    }

    @Scheduled(cron = "${aulara.usage.reconcile-cron:0 45 2 * * *}")
    @SchedulerLock(name = "organization.usage-reconciliation", lockAtLeastFor = "PT5M")
    public void reconcile() {
        jobRuns.record("usage-reconciliation", JobRunRecorder.SCOPE_ALL, this::run);
    }

    /** Visible for testing. Returns how many orgs were reconciled (had an authoritative count read). */
    public int run() {
        int reconciled = 0;
        for (SaasSubscription subscription : subscriptions.findAll()) {
            Long orgId = subscription.getOrganizationId();
            OptionalLong authoritative = courseUsage.activeStudentCount(orgId);
            if (authoritative.isPresent()) {
                usage.reconcile(orgId, authoritative.getAsLong());
                reconciled++;
            }
        }
        if (reconciled > 0) {
            log.info("usage reconciliation: {} organization(s) reconciled", reconciled);
        }
        return reconciled;
    }
}
