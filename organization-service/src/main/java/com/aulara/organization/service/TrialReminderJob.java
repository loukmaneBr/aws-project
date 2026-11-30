package com.aulara.organization.service;

import com.aulara.common.event.SaasBillingReminderEvent;
import com.aulara.common.observability.JobRunRecorder;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.entity.SaasTrialReminder;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import com.aulara.organization.repository.SaasTrialReminderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

/**
 * Nightly trial-ending reminders (Phase H): the humane half of the lock. Before a trial lapses (and,
 * with the lock on, before access stops), the owner is warned at T-7 / T-3 / T-1 so the lock is never a
 * surprise. Emitting is unconditional — a trial ending is worth telling the owner whether or not the
 * lock is enabled — and idempotent: each threshold is recorded in {@code saas_trial_reminders} and fires
 * at most once. Each tenant runs in its own transaction, mirroring {@link TrialExpiryJob}.
 */
@Component
public class TrialReminderJob {

    private static final Logger log = LoggerFactory.getLogger(TrialReminderJob.class);

    private final SaasSubscriptionRepository subscriptions;
    private final SaasTrialReminderRepository reminders;
    private final RegistryEventPublisher publisher;
    private final JobRunRecorder jobRuns;
    private final TransactionTemplate transactionTemplate;
    private final List<Integer> thresholds;

    public TrialReminderJob(SaasSubscriptionRepository subscriptions, SaasTrialReminderRepository reminders,
                            RegistryEventPublisher publisher, JobRunRecorder jobRuns,
                            PlatformTransactionManager transactionManager,
                            @Value("${aulara.commercial.trial-reminder-days:7,3,1}") String thresholdDays) {
        this.subscriptions = subscriptions;
        this.reminders = reminders;
        this.publisher = publisher;
        this.jobRuns = jobRuns;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.thresholds = Arrays.stream(thresholdDays.split(","))
                .map(String::trim).filter(s -> !s.isBlank()).map(Integer::parseInt).toList();
    }

    @Scheduled(cron = "${aulara.commercial.trial-reminder-cron:0 0 8 * * *}")
    @SchedulerLock(name = "organization.trial-reminder", lockAtLeastFor = "PT5M")
    public void sweep() {
        jobRuns.record("trial-reminders", JobRunRecorder.SCOPE_ALL, () -> run(LocalDate.now()));
    }

    /** Visible for testing so a run can be pinned to a date. Returns reminders emitted. */
    public int run(LocalDate today) {
        int sent = 0;
        for (SaasSubscription subscription : subscriptions.findByStatus(SaasSubscriptionStatus.TRIALING)) {
            LocalDate trialEnd = subscription.getTrialEndsAt();
            if (trialEnd == null) {
                continue;
            }
            long daysRemaining = ChronoUnit.DAYS.between(today, trialEnd);
            if (daysRemaining < 0 || !thresholds.contains((int) daysRemaining)) {
                continue; // already lapsed (TrialExpiryJob's job) or not a reminder day
            }
            int threshold = (int) daysRemaining;
            try {
                Boolean did = transactionTemplate.execute(tx -> {
                    if (reminders.existsBySubscriptionIdAndThresholdDays(subscription.getId(), threshold)) {
                        return false; // this threshold already went out — idempotent
                    }
                    reminders.save(new SaasTrialReminder(subscription.getId(), threshold));
                    publisher.publishSaasBillingReminder(new SaasBillingReminderEvent(
                            subscription.getOrganizationId(), "TRIAL_ENDING", trialEnd, threshold));
                    return true;
                });
                if (Boolean.TRUE.equals(did)) {
                    sent++;
                }
            } catch (RuntimeException ex) {
                // One tenant's failure must not stop the sweep for the rest.
                log.error("trial reminder failed for org {}: {}",
                        subscription.getOrganizationId(), ex.toString(), ex);
            }
        }
        if (sent > 0) {
            log.info("trial reminders: {} reminder(s) emitted as of {}", sent, today);
        }
        return sent;
    }
}
