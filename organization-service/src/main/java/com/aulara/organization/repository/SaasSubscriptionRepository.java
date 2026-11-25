package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SaasSubscriptionRepository extends JpaRepository<SaasSubscription, Long> {

    Optional<SaasSubscription> findByOrganizationId(Long organizationId);

    /** The subscriptions of a page of schools (the platform list joins them in memory). */
    List<SaasSubscription> findByOrganizationIdIn(java.util.Collection<Long> organizationIds);

    /** The nightly trial sweep: trials whose end date has passed. */
    List<SaasSubscription> findByStatusAndTrialEndsAtBefore(SaasSubscriptionStatus status, LocalDate date);

    List<SaasSubscription> findByStatus(SaasSubscriptionStatus status);

    /** Every subscription on a band — for re-fanning-out a cap change and guarding band retirement. */
    List<SaasSubscription> findByBandId(Long bandId);

    /** Renewal sweep (Phase G): ACTIVE subscriptions whose term ends on or before a horizon date. */
    List<SaasSubscription> findByStatusAndPeriodEndLessThanEqual(SaasSubscriptionStatus status, LocalDate periodEnd);

    /** Dunning sweep (Phase H): subscriptions of a status whose term ended strictly before a date. */
    List<SaasSubscription> findByStatusAndPeriodEndBefore(SaasSubscriptionStatus status, LocalDate periodEnd);
}
