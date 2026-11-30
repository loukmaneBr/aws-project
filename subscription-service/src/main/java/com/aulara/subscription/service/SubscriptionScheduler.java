package com.aulara.subscription.service;

import com.aulara.common.observability.JobRunRecorder;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.repository.SubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Nightly safety net (spec §4.2 note): statuses are also recomputed inline on every touch, so the
 * UI is never more than one interaction stale — this job catches plans nobody touched.
 *
 * <p>Chunked per organization in its own transaction (Phase 08 — the multi-tenant job pattern):
 * one tenant's failure is logged and does not abort the others.
 */
@Component
public class SubscriptionScheduler {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionScheduler.class);

    private final SubscriptionRepository subscriptions;
    private final SubscriptionLifecycle lifecycle;
    private final JobRunRecorder jobRuns;
    private final TransactionTemplate tx;

    public SubscriptionScheduler(SubscriptionRepository subscriptions, SubscriptionLifecycle lifecycle,
                                 JobRunRecorder jobRuns, PlatformTransactionManager transactionManager) {
        this.subscriptions = subscriptions;
        this.lifecycle = lifecycle;
        this.jobRuns = jobRuns;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(cron = "${aulara.subscription.recompute-cron:0 0 2 * * *}")
    @SchedulerLock(name = "subscription.recompute", lockAtLeastFor = "PT5M")
    public void recomputeAll() {
        jobRuns.record("subscription-recompute", () -> {
            List<Long> orgIds = subscriptions.findDistinctOrganizationIds();
            for (Long orgId : orgIds) {
                try {
                    tx.executeWithoutResult(status -> {
                        var candidates =
                                subscriptions.findByOrganizationIdAndStatusNot(orgId, SubscriptionStatus.EXPIRED);
                        candidates.forEach(lifecycle::refresh);
                        log.info("nightly subscription recompute for org {} ({} candidates)", orgId, candidates.size());
                    });
                } catch (RuntimeException ex) {
                    log.error("nightly recompute failed for org {} — continuing with other orgs", orgId, ex);
                }
            }
        });
    }
}
