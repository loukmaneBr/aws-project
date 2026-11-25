package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Records that a trial-ending reminder for one threshold (e.g. 7 days out) was sent for a subscription
 * (Phase H) — the idempotency ledger that keeps the nightly {@code TrialReminderJob} from re-sending the
 * same countdown. Operational, global (no tenant column).
 */
@Entity
@Table(name = "saas_trial_reminders")
public class SaasTrialReminder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "subscription_id", nullable = false)
    private Long subscriptionId;

    @Column(name = "threshold_days", nullable = false)
    private Integer thresholdDays;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private LocalDateTime sentAt;

    protected SaasTrialReminder() {
        // for JPA
    }

    public SaasTrialReminder(Long subscriptionId, Integer thresholdDays) {
        this.subscriptionId = subscriptionId;
        this.thresholdDays = thresholdDays;
        this.sentAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getSubscriptionId() {
        return subscriptionId;
    }

    public Integer getThresholdDays() {
        return thresholdDays;
    }

    public LocalDateTime getSentAt() {
        return sentAt;
    }
}
