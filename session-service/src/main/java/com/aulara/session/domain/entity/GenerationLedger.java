package com.aulara.session.domain.entity;

import com.aulara.session.domain.enums.GenerationOutcome;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One row per (template, occurrence) the generator has decided on (Phase 22). This ledger — not the
 * sessions table — is the idempotency lock: {@code UNIQUE(template_id, occurrence_date)} means a second
 * generation run (or an overlapping one) cannot double-materialize the same occurrence. It also records
 * the {@link GenerationOutcome} so a run is fully auditable: what was created, skipped for a holiday, or
 * blocked by a conflict — never silent.
 */
@Entity
@Table(name = "generation_ledger")
public class GenerationLedger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "template_id", nullable = false)
    private Long templateId;

    @Column(name = "occurrence_date", nullable = false)
    private LocalDate occurrenceDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GenerationOutcome outcome;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected GenerationLedger() {
        // for JPA
    }

    public GenerationLedger(Long organizationId, Long templateId, LocalDate occurrenceDate,
                            GenerationOutcome outcome, Long sessionId) {
        this.organizationId = organizationId;
        this.templateId = templateId;
        this.occurrenceDate = occurrenceDate;
        this.outcome = outcome;
        this.sessionId = sessionId;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getTemplateId() {
        return templateId;
    }

    public LocalDate getOccurrenceDate() {
        return occurrenceDate;
    }

    public GenerationOutcome getOutcome() {
        return outcome;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = LocalDateTime.now();
    }
}
