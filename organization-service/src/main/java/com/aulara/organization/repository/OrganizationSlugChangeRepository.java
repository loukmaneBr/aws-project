package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.OrganizationSlugChange;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrganizationSlugChangeRepository extends JpaRepository<OrganizationSlugChange, Long> {

    List<OrganizationSlugChange> findByOrganizationIdOrderByChangedAtDesc(Long organizationId);

    long deleteByOrganizationId(Long organizationId);
}
