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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;

/**
 * Nightly dunning (Phase H): an ACTIVE subscription whose paid term has ended without being renewed is
 * moved to {@code PAST_DUE} — which, with the lock enabled, blocks the tenant's login until they settle.
 * A paid renewal rolls {@code period_end} forward ({@link SaasSubscriptionService#markSettled}), so a
 * centre that paid never matches; only one that let its term lapse does.
 *
 * <p><b>Dark by default.</b> The whole auto-lock behaviour is gated by
 * {@code aulara.commercial.lock-on-past-due}; with it off this job does nothing, so nothing an operator
 * hasn't opted into ever cuts a centre off. Grace ({@code lock-grace-days}) delays the lock past the
 * term end. Each tenant runs in its own transaction, mirroring {@link TrialExpiryJob}.
 */
@Component
public class DunningJob {

    private static final Logger log = LoggerFactory.getLogger(DunningJob.class);

    private final SaasSubscriptionRepository subscriptions;
    private final SaasSubscriptionLifecycle lifecycle;
    private final JobRunRecorder jobRuns;
    private final TransactionTemplate transactionTemplate;
    private final boolean lockOnPastDue;
    private final int graceDays;

    public DunningJob(SaasSubscriptionRepository subscriptions, SaasSubscriptionLifecycle lifecycle,
                      JobRunRecorder jobRuns, PlatformTransactionManager transactionManager,
                      @Value("${aulara.commercial.lock-on-past-due:false}") boolean lockOnPastDue,
                      @Value("${aulara.commercial.lock-grace-days:0}") int graceDays) {
        this.subscriptions = subscriptions;
        this.lifecycle = lifecycle;
        this.jobRuns = jobRuns;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.lockOnPastDue = lockOnPastDue;
        this.graceDays = graceDays;
    }

    @Scheduled(cron = "${aulara.commercial.dunning-cron:0 45 2 * * *}")
    @SchedulerLock(name = "organization.dunning", lockAtLeastFor = "PT5M")
    public void sweep() {
        jobRuns.record("dunning", JobRunRecorder.SCOPE_ALL, () -> run(LocalDate.now()));
    }

    /** Visible for testing so a sweep can run against a pinned date. Returns tenants moved to PAST_DUE. */
    public int run(LocalDate today) {
        if (!lockOnPastDue) {
            return 0; // dark by default — no automatic ACTIVE -> PAST_DUE unless the lock is enabled
        }
        LocalDate cutoff = today.minusDays(graceDays);
        List<SaasSubscription> overdue =
                subscriptions.findByStatusAndPeriodEndBefore(SaasSubscriptionStatus.ACTIVE, cutoff);
        int locked = 0;
        for (SaasSubscription subscription : overdue) {
            try {
                Boolean moved = transactionTemplate.execute(tx -> {
                    SaasSubscription managed = subscriptions.findById(subscription.getId()).orElseThrow();
                    if (managed.getStatus() == SaasSubscriptionStatus.ACTIVE
                            && managed.getPeriodEnd() != null && managed.getPeriodEnd().isBefore(cutoff)) {
                        lifecycle.transition(managed, SaasSubscriptionStatus.PAST_DUE, "term ended unpaid");
                        return true;
                    }
                    return false;
                });
                if (Boolean.TRUE.equals(moved)) {
                    locked++;
                }
            } catch (RuntimeException ex) {
                // One tenant's failure must not stop the sweep for the rest.
                log.error("dunning failed for org {}: {}", subscription.getOrganizationId(), ex.toString(), ex);
            }
        }
        if (locked > 0) {
            log.info("dunning: {} organization(s) moved to PAST_DUE (term ended unpaid) as of {}", locked, today);
        }
        return locked;
    }
}
