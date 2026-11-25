package com.aulara.session.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A day the whole organization is closed (Phase 21). Org-level by council decision — no per-branch
 * holidays. One row per date ({@code UNIQUE(org, date)}). The generator (Phase 22) skips these dates
 * when materializing sessions via {@code isHoliday}.
 */
@Entity
@Table(name = "org_holidays")
public class OrgHoliday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "holiday_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false, length = 120)
    private String label;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected OrgHoliday() {
        // for JPA
    }

    public OrgHoliday(Long organizationId, LocalDate date, String label) {
        this.organizationId = organizationId;
        this.date = date;
        this.label = label;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public LocalDate getDate() {
        return date;
    }

    public String getLabel() {
        return label;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = LocalDateTime.now();
    }
}
