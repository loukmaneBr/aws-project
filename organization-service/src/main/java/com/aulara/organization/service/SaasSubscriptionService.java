package com.aulara.organization.service;

import com.aulara.organization.audit.PlatformAuditNotes;
import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.event.SaasSubscriptionChangedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.BillingInterval;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.PlanBandRepository;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The commercial subscription of a tenant (Phase 17): provisioning onto a trial, moving bands, and the
 * operator decisions that change access. All status writes funnel through
 * {@link SaasSubscriptionLifecycle} so every transition is evented exactly once.
 */
@Service
public class SaasSubscriptionService {

    private static final Logger log = LoggerFactory.getLogger(SaasSubscriptionService.class);

    private final SaasSubscriptionRepository subscriptions;
    private final PlanBandRepository bands;
    private final SaasSubscriptionLifecycle lifecycle;
    private final RegistryEventPublisher publisher;
    private final int trialDays;
    private final String defaultBandCode;
    private final BillingInterval defaultInterval;
    private final AuditRecorder audit;

    public SaasSubscriptionService(SaasSubscriptionRepository subscriptions, PlanBandRepository bands,
                                   SaasSubscriptionLifecycle lifecycle, RegistryEventPublisher publisher,
                                   AuditRecorder audit,
                                   @Value("${aulara.commercial.trial-days:30}") int trialDays,
                                   @Value("${aulara.commercial.default-band:SMALL}") String defaultBandCode,
                                   @Value("${aulara.commercial.default-interval:ANNUAL}") BillingInterval defaultInterval) {
        this.subscriptions = subscriptions;
        this.bands = bands;
        this.lifecycle = lifecycle;
        this.publisher = publisher;
        this.audit = audit;
        this.trialDays = trialDays;
        this.defaultBandCode = defaultBandCode;
        this.defaultInterval = defaultInterval;
    }

    /**
     * A newly provisioned organization starts on a trial (Phase 02 provisioning calls this). Idempotent:
     * re-provisioning an organization that already has a subscription returns the existing one rather
     * than restarting its trial.
     */
    @Transactional
    public SaasSubscription startTrial(Long organizationId) {
        return subscriptions.findByOrganizationId(organizationId).orElseGet(() -> {
            // The operator-chosen default band (Phase F), falling back to the seed code if none is set.
            PlanBand band = bands.findFirstByDefaultBandTrueAndActiveTrueOrderBySortOrderAsc()
                    .orElseGet(() -> requireBand(defaultBandCode));
            LocalDate today = LocalDate.now();
            SaasSubscription created = subscriptions.save(new SaasSubscription(
                    organizationId, band.getId(), SaasSubscriptionStatus.TRIALING, today,
                    today.plusDays(trialDays), defaultInterval));
            log.info("saas subscription: org {} provisioned TRIALING on band {} until {}",
                    organizationId, band.getCode(), created.getTrialEndsAt());
            // The "birth" event (Phase 18): provisioning carries the band's allowance to the entitlement
            // cache immediately, so the growth gate knows a new centre's limit from day one rather than
            // only after its first status transition. Rides the outbox with the provisioning transaction.
            publisher.publishSaasSubscriptionChanged(new SaasSubscriptionChangedEvent(
                    organizationId, "NONE", SaasSubscriptionStatus.TRIALING.name(), band.getCode(),
                    band.getMaxActiveStudents(), band.getMaxActiveTeachers(), created.getTrialEndsAt(), "provisioned"));
            return created;
        });
    }

    @Transactional(readOnly = true)
    public SaasSubscription requireByOrganization(Long organizationId) {
        return subscriptions.findByOrganizationId(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("SaasSubscription", organizationId));
    }

    @Transactional(readOnly = true)
    public PlanBand bandOf(SaasSubscription subscription) {
        return bands.findById(subscription.getBandId())
                .orElseThrow(() -> new ResourceNotFoundException("PlanBand", subscription.getBandId()));
    }

    /**
     * Moves a tenant to another band. The cap is <b>advisory here</b> — exceeding it is a
     * conversation about upgrading, not an error that blocks the operator from recording reality.
     * Enforcement arrives in Phase 18, and even there it does not suspend anyone.
     */
    @Transactional
    public SaasSubscription assignBand(Long organizationId, String bandCode) {
        SaasSubscription subscription = requireByOrganization(organizationId);
        PlanBand band = requireBand(bandCode);
        subscription.moveToBand(band.getId());
        PlatformAuditNotes.note("plan band -> " + band.getCode());
        log.info("saas subscription: org {} moved to band {} (cap {} students)",
                organizationId, band.getCode(), band.getMaxActiveStudents());
        // The new limits reach the entitlement caches at once (status unchanged) — without this a plan change
        // would only take effect at the next unrelated commercial transition.
        publisher.publishSaasSubscriptionChanged(new SaasSubscriptionChangedEvent(
                organizationId, subscription.getStatus().name(), subscription.getStatus().name(),
                band.getCode(), band.getMaxActiveStudents(), band.getMaxActiveTeachers(),
                subscription.getTrialEndsAt(), "band changed"));
        return subscription;
    }

    /** Operator decision — the only path to SUSPENDED. Access stops; data is untouched. */
    @Transactional
    public SaasSubscription suspend(Long organizationId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException("A reason is required to suspend an organization");
        }
        return lifecycle.transition(requireByOrganization(organizationId),
                SaasSubscriptionStatus.SUSPENDED, reason);
    }

    /** Restores access immediately — the inverse of suspension, with nothing to rebuild. */
    @Transactional
    public SaasSubscription restore(Long organizationId, String reason) {
        return lifecycle.transition(requireByOrganization(organizationId),
                SaasSubscriptionStatus.ACTIVE, reason != null ? reason : "restored by platform operator");
    }

    /** The centre is leaving. Terminal commercially; their data is never destroyed by this. */
    @Transactional
    public SaasSubscription cancel(Long organizationId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException("A reason is required to cancel a subscription");
        }
        return lifecycle.transition(requireByOrganization(organizationId),
                SaasSubscriptionStatus.CANCELLED, reason);
    }

    /**
     * A settled invoice's effect on the subscription (Phase G): advance the paid-through term to the
     * invoice's period (forward only) and bring a trialing/past-due centre back to ACTIVE.
     */
    @Transactional
    public void markSettled(Long organizationId, LocalDate periodStart, LocalDate periodEnd, String reason) {
        SaasSubscription subscription = requireByOrganization(organizationId);
        if (periodEnd != null
                && (subscription.getPeriodEnd() == null || periodEnd.isAfter(subscription.getPeriodEnd()))) {
            subscription.renewTerm(periodStart, periodEnd);
        }
        if (subscription.getStatus() == SaasSubscriptionStatus.PAST_DUE
                || subscription.getStatus() == SaasSubscriptionStatus.TRIALING) {
            lifecycle.transition(subscription, SaasSubscriptionStatus.ACTIVE, reason);
        }
    }

    /** Operator sets the billing cadence (Phase G); takes effect on the next draft/renewal. */
    @Transactional
    public SaasSubscription setInterval(Long organizationId, BillingInterval interval) {
        SaasSubscription subscription = requireByOrganization(organizationId);
        subscription.changeInterval(interval);
        log.info("saas subscription: org {} billing interval -> {}", organizationId, interval);
        return subscription;
    }

    /**
     * Operator sets an introductory price (Phase J) that invoicing uses until {@code until}. A reason is
     * mandatory and audited — a granted price that vanished unexplained is an audit hole, like a void.
     */
    @Transactional
    public SaasSubscription setIntroPrice(Long organizationId, BigDecimal price, LocalDate until, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException("A reason is required to set an introductory price");
        }
        SaasSubscription subscription = requireByOrganization(organizationId);
        subscription.setIntroPrice(price, until, reason);
        audit.recordFor(organizationId, "subscription.intro_price.set", "SaasSubscription", subscription.getId(),
                "intro price " + price + " until " + until, reason);
        log.info("saas subscription: org {} intro price -> {} until {}", organizationId, price, until);
        return subscription;
    }

    /** The org's active-student allowance from its band, or empty if it has no subscription yet. */
    @Transactional(readOnly = true)
    public java.util.Optional<Integer> findAllowance(Long organizationId) {
        return subscriptions.findByOrganizationId(organizationId)
                .flatMap(sub -> bands.findById(sub.getBandId()))
                .map(PlanBand::getMaxActiveStudents);
    }

    /** The org's active-teacher allowance from its band, or empty if it has no subscription yet. */
    @Transactional(readOnly = true)
    public java.util.Optional<Integer> findTeacherAllowance(Long organizationId) {
        return subscriptions.findByOrganizationId(organizationId)
                .flatMap(sub -> bands.findById(sub.getBandId()))
                .map(PlanBand::getMaxActiveTeachers);
    }

    /**
     * Re-broadcasts a band's (possibly new) allowance to every subscription on it (Phase F), so Phase
     * 18's entitlement cache updates without a deploy. Status is unchanged — this is an allowance
     * refresh, not a transition — so it does not funnel through the lifecycle.
     */
    @Transactional
    public int refanoutBand(Long bandId) {
        PlanBand band = bands.findById(bandId)
                .orElseThrow(() -> new ResourceNotFoundException("PlanBand", bandId));
        java.util.List<SaasSubscription> subs = subscriptions.findByBandId(bandId);
        for (SaasSubscription sub : subs) {
            publisher.publishSaasSubscriptionChanged(new SaasSubscriptionChangedEvent(
                    sub.getOrganizationId(), sub.getStatus().name(), sub.getStatus().name(),
                    band.getCode(), band.getMaxActiveStudents(), band.getMaxActiveTeachers(), sub.getTrialEndsAt(),
                    "band cap updated"));
        }
        return subs.size();
    }

    /** True when any non-cancelled subscription still references this band (blocks retiring it). */
    @Transactional(readOnly = true)
    public boolean hasLiveSubscribers(Long bandId) {
        return subscriptions.findByBandId(bandId).stream()
                .anyMatch(s -> s.getStatus() != SaasSubscriptionStatus.CANCELLED);
    }

    private PlanBand requireBand(String code) {
        return bands.findByCode(code)
                .orElseThrow(() -> new BadRequestException("Unknown plan band: " + code));
    }
}
