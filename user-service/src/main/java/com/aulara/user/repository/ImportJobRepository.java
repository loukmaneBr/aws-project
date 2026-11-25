package com.aulara.user.repository;

import com.aulara.user.domain.entity.ImportJob;
import com.aulara.user.domain.enums.ImportStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Every finder is organization-scoped — an import job id only ever resolves within the caller's tenant,
 * so one admin can never read, confirm, or expire another organization's import (belt to the RLS braces).
 */
public interface ImportJobRepository extends JpaRepository<ImportJob, Long> {

    Optional<ImportJob> findByIdAndOrganizationId(Long id, Long organizationId);

    Page<ImportJob> findByOrganizationIdOrderByCreatedAtDesc(Long organizationId, Pageable pageable);

    /** Un-confirmed previews past their window — swept (and their staged PII dropped) by the purge job. */
    List<ImportJob> findByStatusAndCreatedAtBefore(ImportStatus status, LocalDateTime cutoff);
}
