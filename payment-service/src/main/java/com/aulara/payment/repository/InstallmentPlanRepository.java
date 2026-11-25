package com.aulara.payment.repository;

import com.aulara.payment.domain.entity.InstallmentPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface InstallmentPlanRepository extends JpaRepository<InstallmentPlan, Long> {

    Optional<InstallmentPlan> findByIdAndOrganizationId(Long id, Long organizationId);
}
