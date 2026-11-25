package com.aulara.subscription.service;

import com.aulara.common.event.SubscriptionExpiredEvent;
import com.aulara.common.event.SubscriptionExpiringSoonEvent;
import com.aulara.subscription.client.UserGateway;
import com.aulara.subscription.domain.entity.Subscription;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.domain.enums.SubscriptionType;
import com.aulara.subscription.messaging.SubscriptionEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * The single writer of {@code Subscription.status} (spec §4.2 — derived, never client-writable):
 * EXPIRED when the end date has passed, or (for a PACK) its sessions are exhausted; EXPIRING_SOON when
 * the end date is within {@code expiringDays}, or (for a PACK) few sessions remain. A MONTHLY plan is
 * time-based — date only (Phase D). Transitions publish their event exactly once. EXPIRED is terminal.
 */
@Component
public class SubscriptionLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionLifecycle.class);

    private final SubscriptionEventPublisher publisher;
    private final UserGateway users;
    private final OrgTime orgTime;
    private final int expiringDays;
    private final int expiringSessionsLeft;

    public SubscriptionLifecycle(SubscriptionEventPublisher publisher, UserGateway users, OrgTime orgTime,
                                 @Value("${aulara.subscription.expiring-days:3}") int expiringDays,
                                 @Value("${aulara.subscription.expiring-sessions-left:2}") int expiringSessionsLeft) {
        this.publisher = publisher;
        this.users = users;
        this.orgTime = orgTime;
        this.expiringDays = expiringDays;
        this.expiringSessionsLeft = expiringSessionsLeft;
    }

    /**
     * M8: the status to <b>display</b> for a subscription, derived purely — no write, no transition event,
     * no remote recipient lookup. Reads use this instead of {@link #refresh} so a GET never fans out into
     * user-service calls or publishes a burst of events; the persisted status and its notifications are
     * reconciled by the nightly sweep and by mutations/consumers (which still call {@code refresh}).
     * EXPIRED is terminal, so it is shown as-is.
     */
    public SubscriptionStatus displayStatus(Subscription subscription) {
        if (subscription.getStatus() == SubscriptionStatus.EXPIRED) {
            return SubscriptionStatus.EXPIRED;
        }
        return statusFor(subscription, orgTime.today(subscription.getOrganizationId()));
    }

    /** Pure derivation — package-visible for unit testing. */
    SubscriptionStatus statusFor(Subscription subscription, LocalDate today) {
        // Phase D: a PACK is session-based (expires on exhaustion OR date); a MONTHLY plan is time-based
        // (date only — it carries no session count).
        boolean sessionBased = subscription.getType() == SubscriptionType.PACK
                && subscription.getTotalSessions() != null;
        if (subscription.getEndDate().isBefore(today)
                || (sessionBased && subscription.getUsedSessions() >= subscription.getTotalSessions())) {
            return SubscriptionStatus.EXPIRED;
        }
        if (!subscription.getEndDate().isAfter(today.plusDays(expiringDays))
                || (sessionBased && subscription.sessionsLeft() <= expiringSessionsLeft)) {
            return SubscriptionStatus.EXPIRING_SOON;
        }
        return SubscriptionStatus.ACTIVE;
    }

    /**
     * Recomputes and applies the derived status; publishes the transition event on change.
     * Call inside a transaction that owns the entity.
     */
    public Subscription refresh(Subscription subscription) {
        SubscriptionStatus current = subscription.getStatus();
        if (current == SubscriptionStatus.EXPIRED) {
            return subscription; // terminal
        }
        // Judge expiry in the org's own calendar day (H3), not the server's.
        SubscriptionStatus derived = statusFor(subscription, orgTime.today(subscription.getOrganizationId()));
        if (derived == current) {
            return subscription;
        }
        subscription.applyStatus(derived);
        publishTransition(subscription, derived);
        return subscription;
    }

    /** Retire without notification — used when a renewal replaces the plan. */
    public void retireSilently(Subscription subscription) {
        subscription.applyStatus(SubscriptionStatus.EXPIRED);
    }

    private void publishTransition(Subscription subscription, SubscriptionStatus derived) {
        List<Long> recipients = safeRecipients(subscription.getStudentId());
        switch (derived) {
            case EXPIRED -> publisher.publishExpired(new SubscriptionExpiredEvent(
                    subscription.getId(), subscription.getStudentId(), recipients));
            case EXPIRING_SOON -> publisher.publishExpiringSoon(new SubscriptionExpiringSoonEvent(
                    subscription.getId(), subscription.getStudentId(), subscription.getEndDate(),
                    subscription.sessionsLeft(), recipients));
            default -> { /* transitions back to ACTIVE never notify */ }
        }
    }

    private List<Long> safeRecipients(Long studentId) {
        try {
            return users.recipientsOf(studentId);
        } catch (RuntimeException ex) {
            // The state change must not fail because recipients could not be resolved;
            // notification-service will fall back to the student id.
            log.warn("could not resolve recipients for student {}: {}", studentId, ex.toString());
            return List.of(studentId);
        }
    }
}
