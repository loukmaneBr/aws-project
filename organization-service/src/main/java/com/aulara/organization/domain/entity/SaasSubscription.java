package com.aulara.organization.domain.entity;

import com.aulara.organization.domain.enums.BillingInterval;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A tenant's commercial subscription to Aulara (Phase 17) — one per organization.
 *
 * <p>Deliberately not to be confused with {@code subscription-service}'s Subscription, which is a
 * family's lesson pack. This one is what the centre owes us; that one is what a parent owes the
 * centre. They live in different databases and never reference each other.
 */
@Entity
@Table(name = "saas_subscriptions")
public class SaasSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false, unique = true)
    private Long organizationId;

    @Column(name = "band_id", nullable = false)
    private Long bandId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private SaasSubscriptionStatus status;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @Column(name = "period_end")
    private LocalDate periodEnd;

    @Column(name = "trial_ends_at")
    private LocalDate trialEndsAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_interval", nullable = false, length = 8)
    private BillingInterval billingInterval;

    /** An introductory price used by invoicing while {@code today <= introPriceUntil} (Phase J). */
    @Column(name = "intro_price", precision = 10, scale = 2)
    private BigDecimal introPrice;

    @Column(name = "intro_price_until")
    private LocalDate introPriceUntil;

    @Column(name = "intro_reason", length = 500)
    private String introReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected SaasSubscription() {
        // for JPA
    }

    public SaasSubscription(Long organizationId, Long bandId, SaasSubscriptionStatus status,
                            LocalDate periodStart, LocalDate trialEndsAt, BillingInterval billingInterval) {
        this.organizationId = organizationId;
        this.bandId = bandId;
        this.status = status;
        this.periodStart = periodStart;
        this.trialEndsAt = trialEndsAt;
        this.billingInterval = billingInterval;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getBandId() {
        return bandId;
    }

    public SaasSubscriptionStatus getStatus() {
        return status;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public LocalDate getPeriodEnd() {
        return periodEnd;
    }

    public LocalDate getTrialEndsAt() {
        return trialEndsAt;
    }

    public BillingInterval getBillingInterval() {
        return billingInterval;
    }

    public BigDecimal getIntroPrice() {
        return introPrice;
    }

    public LocalDate getIntroPriceUntil() {
        return introPriceUntil;
    }

    public String getIntroReason() {
        return introReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /** Applied only by the lifecycle service — status is derived or operator-set, never client-set. */
    public void applyStatus(SaasSubscriptionStatus status) {
        this.status = status;
        touch();
    }

    public void moveToBand(Long bandId) {
        this.bandId = bandId;
        touch();
    }

    public void extendTrialTo(LocalDate trialEndsAt) {
        this.trialEndsAt = trialEndsAt;
        touch();
    }

    /** Advances the paid-through term (Phase G) — set from the invoice whose payment settled it. */
    public void renewTerm(LocalDate periodStart, LocalDate periodEnd) {
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        touch();
    }

    /** Switches the billing cadence; takes effect on the next draft/renewal, never retroactively. */
    public void changeInterval(BillingInterval billingInterval) {
        this.billingInterval = billingInterval;
        touch();
    }

    /** Sets (or clears, with nulls) an introductory price used by invoicing while it is in force (Phase J). */
    public void setIntroPrice(BigDecimal price, LocalDate until, String reason) {
        this.introPrice = price;
        this.introPriceUntil = until;
        this.introReason = reason;
        touch();
    }

    private void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
