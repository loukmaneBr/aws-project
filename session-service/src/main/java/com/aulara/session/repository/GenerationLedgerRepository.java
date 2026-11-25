package com.aulara.session.repository;

import com.aulara.session.domain.entity.GenerationLedger;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface GenerationLedgerRepository extends JpaRepository<GenerationLedger, Long> {

    /** The idempotency fast-path: has this (template, occurrence) already been decided? */
    boolean existsByTemplateIdAndOccurrenceDate(Long templateId, LocalDate occurrenceDate);

    /** A run's outcomes for a template (visibility endpoint). */
    List<GenerationLedger> findByOrganizationIdAndTemplateIdOrderByOccurrenceDateAsc(
            Long organizationId, Long templateId);

    /** Future ledger rows for a template — the reconcile set when a template is edited. */
    List<GenerationLedger> findByTemplateIdAndOccurrenceDateGreaterThanEqual(Long templateId, LocalDate from);
}
