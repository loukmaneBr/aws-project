package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.SaasTrialReminder;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SaasTrialReminderRepository extends JpaRepository<SaasTrialReminder, Long> {

    boolean existsBySubscriptionIdAndThresholdDays(Long subscriptionId, Integer thresholdDays);
}
