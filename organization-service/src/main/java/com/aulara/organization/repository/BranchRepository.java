package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.Branch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BranchRepository extends JpaRepository<Branch, Long> {

    List<Branch> findByOrganizationId(Long organizationId);

    boolean existsByOrganizationIdAndName(Long organizationId, String name);
}
