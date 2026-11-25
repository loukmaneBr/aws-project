package com.aulara.course.repository;

import com.aulara.course.domain.entity.BranchRef;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BranchRefRepository extends JpaRepository<BranchRef, Long> {

    Optional<BranchRef> findByIdAndOrganizationId(Long id, Long organizationId);
}
