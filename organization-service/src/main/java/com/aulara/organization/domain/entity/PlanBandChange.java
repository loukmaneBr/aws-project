package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * A single audited change to a {@link PlanBand} (Phase F) — the catalog history that survives in-place
 * edits. Global platform bookkeeping (no tenant column), written by {@code PlanAdminService}.
 */
@Entity
@Table(name = "plan_band_changes")
public class PlanBandChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "band_id", nullable = false)
    private Long bandId;

    @Column(nullable = false, length = 40)
    private String field;

    @Column(name = "old_value", length = 120)
    private String oldValue;

    @Column(name = "new_value", length = 120)
    private String newValue;

    @Column(name = "changed_by", nullable = false, length = 120)
    private String changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private LocalDateTime changedAt;

    protected PlanBandChange() {
        // for JPA
    }

    public PlanBandChange(Long bandId, String field, String oldValue, String newValue, String changedBy) {
        this.bandId = bandId;
        this.field = field;
        this.oldValue = oldValue;
        this.newValue = newValue;
        this.changedBy = changedBy;
        this.changedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getBandId() {
        return bandId;
    }

    public String getField() {
        return field;
    }

    public String getOldValue() {
        return oldValue;
    }

    public String getNewValue() {
        return newValue;
    }

    public String getChangedBy() {
        return changedBy;
    }

    public LocalDateTime getChangedAt() {
        return changedAt;
    }
}
