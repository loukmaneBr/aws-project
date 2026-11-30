package com.aulara.organization.service;

import com.aulara.common.observability.JobRunRecorder;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDate;
import java.util.List;

/**
 * Nightly trial sweep (Phase 17): a trial that has run out moves to {@code PAST_DUE} — a billing
 * signal, not a lockout. <b>It never suspends anyone.</b> A centre whose trial lapsed still opens the
 * app tomorrow and takes attendance; someone from the platform follows up about an invoice.
 *
 * <p>Each organization is processed in its own transaction, following the pattern established by the
 * nightly subscription job: one tenant whose transition fails must not stop the sweep for everyone
 * else. Idempotent — a second run the same night finds nothing left to do, because the first run
 * already moved those rows out of TRIALING.
 */
@Component
public class TrialExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(TrialExpiryJob.class);

    private final SaasSubscriptionRepository subscriptions;
    private final SaasSubscriptionLifecycle lifecycle;
    private final JobRunRecorder jobRuns;
    private final TransactionTemplate transactionTemplate;
    private final int graceDays;

    public TrialExpiryJob(SaasSubscriptionRepository subscriptions, SaasSubscriptionLifecycle lifecycle,
                          JobRunRecorder jobRuns, PlatformTransactionManager transactionManager,
                          @Value("${aulara.commercial.lock-grace-days:0}") int graceDays) {
        this.subscriptions = subscriptions;
        this.lifecycle = lifecycle;
        this.jobRuns = jobRuns;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.graceDays = graceDays;
    }

    @Scheduled(cron = "${aulara.commercial.trial-sweep-cron:0 15 2 * * *}")
    @SchedulerLock(name = "organization.trial-expiry", lockAtLeastFor = "PT5M")
    public void sweep() {
        jobRuns.record("trial-sweep", JobRunRecorder.SCOPE_ALL, () -> run(LocalDate.now()));
    }

    /** Visible for testing so a sweep can be run against a pinned date. */
    public int run(LocalDate today) {
        // Phase H: an optional grace window delays the lapse (and thus the lock) past the trial end.
        List<SaasSubscription> lapsed = subscriptions.findByStatusAndTrialEndsAtBefore(
                SaasSubscriptionStatus.TRIALING, today.minusDays(graceDays));
        int moved = 0;
        for (SaasSubscription subscription : lapsed) {
            try {
                transactionTemplate.executeWithoutResult(tx -> {
                    SaasSubscription managed = subscriptions.findById(subscription.getId()).orElseThrow();
                    lifecycle.refresh(managed, today);
                });
                moved++;
            } catch (RuntimeException ex) {
                // One tenant's failure must not stop the sweep for the rest.
                log.error("trial sweep failed for org {}: {}",
                        subscription.getOrganizationId(), ex.toString(), ex);
            }
        }
        if (moved > 0) {
            log.info("trial sweep: {} organization(s) moved out of TRIALING as of {}", moved, today);
        }
        return moved;
    }
}
