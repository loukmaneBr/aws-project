package com.aulara.user.repository;

import com.aulara.user.domain.entity.BranchRef;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BranchRefRepository extends JpaRepository<BranchRef, Long> {

    boolean existsByIdAndOrganizationId(Long id, Long organizationId);
}
