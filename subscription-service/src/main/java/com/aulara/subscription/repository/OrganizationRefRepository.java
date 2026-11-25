package com.aulara.subscription.repository;

import com.aulara.subscription.domain.entity.OrganizationRef;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationRefRepository extends JpaRepository<OrganizationRef, Long> {
}
