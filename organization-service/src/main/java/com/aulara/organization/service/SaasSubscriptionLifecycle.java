package com.aulara.organization.service;

import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.event.SaasBillingReminderEvent;
import com.aulara.common.event.SaasSubscriptionChangedEvent;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.PlanBandRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * The single writer of {@link SaasSubscriptionStatus} — the same discipline subscription-service uses
 * for family plans: status is derived or deliberately set, never client-writable, and every transition
 * publishes exactly one event.
 *
 * <p><b>What is automatic and what is not.</b> A lapsed trial becomes {@code PAST_DUE} on its own, and
 * a settled invoice returns a centre to {@code ACTIVE}. Nothing ever moves to {@code SUSPENDED}
 * automatically. Suspension cuts a centre off from its own attendance and payment records mid-term, so
 * it is a decision a person makes and signs their name to — not a consequence of a cron job noticing a
 * date. Usage over a band cap never suspends either; that is Phase 18's business, and its answer is
 * also not suspension.
 *
 * <p>The organization's own status mirrors the commercial one, because that is what the registry
 * read-model already propagates to every service and what the login gate already reads.
 */
@Component
public class SaasSubscriptionLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SaasSubscriptionLifecycle.class);

    private final OrganizationRepository organizations;
    private final PlanBandRepository bands;
    private final RegistryEventPublisher publisher;
    private final boolean lockOnPastDue;

    public SaasSubscriptionLifecycle(OrganizationRepository organizations, PlanBandRepository bands,
                                     RegistryEventPublisher publisher,
                                     @org.springframework.beans.factory.annotation.Value(
                                             "${aulara.commercial.lock-on-past-due:false}") boolean lockOnPastDue) {
        this.organizations = organizations;
        this.bands = bands;
        this.publisher = publisher;
        this.lockOnPastDue = lockOnPastDue;
    }

    /**
     * Pure derivation — package-visible for unit testing. Only answers what the <em>passage of time</em>
     * implies; operator decisions (suspend, cancel, restore) are applied directly and are never
     * overridden here, which is why the terminal and deliberate states return unchanged.
     */
    static SaasSubscriptionStatus statusFor(SaasSubscription subscription, LocalDate today) {
        SaasSubscriptionStatus current = subscription.getStatus();
        if (current == SaasSubscriptionStatus.SUSPENDED
                || current == SaasSubscriptionStatus.CANCELLED
                || current == SaasSubscriptionStatus.PAST_DUE) {
            return current; // deliberate or already-signalled: time does not change these
        }
        if (current == SaasSubscriptionStatus.TRIALING) {
            LocalDate trialEnd = subscription.getTrialEndsAt();
            // The trial runs THROUGH its end date; it lapses the day after.
            return trialEnd != null && today.isAfter(trialEnd)
                    ? SaasSubscriptionStatus.PAST_DUE
                    : SaasSubscriptionStatus.TRIALING;
        }
        return current; // ACTIVE stays active until an operator or an invoice says otherwise
    }

    /** Recomputes the time-derived status and applies it, publishing the transition if it changed. */
    public SaasSubscription refresh(SaasSubscription subscription, LocalDate today) {
        SaasSubscriptionStatus derived = statusFor(subscription, today);
        if (derived == subscription.getStatus()) {
            return subscription;
        }
        return transition(subscription, derived, "trial lapsed");
    }

    /**
     * Applies a status and publishes the change. Every commercial transition in the system funnels
     * through here so the event can never be forgotten at a call site.
     */
    public SaasSubscription transition(SaasSubscription subscription, SaasSubscriptionStatus next, String reason) {
        SaasSubscriptionStatus previous = subscription.getStatus();
        if (previous == next) {
            return subscription;
        }
        subscription.applyStatus(next);
        mirrorToOrganization(subscription.getOrganizationId(), next);

        PlanBand band = bands.findById(subscription.getBandId()).orElse(null);
        log.info("saas subscription: org {} {} -> {} ({})",
                subscription.getOrganizationId(), previous, next, reason);
        publisher.publishSaasSubscriptionChanged(new SaasSubscriptionChangedEvent(
                subscription.getOrganizationId(), previous.name(), next.name(),
                band != null ? band.getCode() : null,
                band != null ? band.getMaxActiveStudents() : null,
                band != null ? band.getMaxActiveTeachers() : null,
                subscription.getTrialEndsAt(), reason));
        // Phase H: when the lock is enabled, moving into PAST_DUE tells the owner why access stopped and
        // how to restore it. Fires once per lock — the transition itself is the once-only trigger.
        if (next == SaasSubscriptionStatus.PAST_DUE && lockOnPastDue) {
            publisher.publishSaasBillingReminder(new SaasBillingReminderEvent(
                    subscription.getOrganizationId(), "LOCKED", subscription.getTrialEndsAt(), 0));
        }
        return subscription;
    }

    /**
     * Keeps the tenant's own status in step with its commercial one. Only SUSPENDED actually gates
     * access; the others are informational, but mirroring them means the platform console and every
     * service's registry replica tell the same story.
     */
    private void mirrorToOrganization(Long organizationId, SaasSubscriptionStatus status) {
        organizations.findById(organizationId).ifPresent(org -> {
            OrganizationStatus mirrored = switch (status) {
                case TRIALING -> OrganizationStatus.TRIAL;
                case ACTIVE -> OrganizationStatus.ACTIVE;
                case PAST_DUE -> OrganizationStatus.PAST_DUE;
                case SUSPENDED -> OrganizationStatus.SUSPENDED;
                case CANCELLED -> OrganizationStatus.SUSPENDED; // access ends; data is never destroyed
            };
            if (org.getStatus() != OrganizationStatus.ARCHIVED && org.getStatus() != mirrored) {
                org.changeStatus(mirrored);
                // Propagate to every registry replica (Phase H). The login gate reads the mirrored status
                // from its local read-model, so a lock/unlock/suspend must reach user-service — not just
                // this database. Rides the outbox with the transition, exactly once.
                publisher.publishOrganizationUpdated(new OrganizationUpdatedEvent(
                        org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
            }
        });
    }

    /** Exposed for the console: does this status stop a tenant logging in? */
    public static boolean blocksAccess(Organization organization) {
        return organization.getStatus() == OrganizationStatus.SUSPENDED
                || organization.getStatus() == OrganizationStatus.ARCHIVED;
    }
}
