package com.aulara.session.repository;

import com.aulara.session.domain.entity.BranchRef;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BranchRefRepository extends JpaRepository<BranchRef, Long> {

    /** Validates a branch belongs to the org (Phase 21 room creation). */
    Optional<BranchRef> findByIdAndOrganizationId(Long id, Long organizationId);
}
