package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** A school slug changed (platform action, V17). Audit trail only: the old slug stops resolving. */
@Entity
@Table(name = "organization_slug_history")
public class OrganizationSlugChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "old_slug", nullable = false, length = 50)
    private String oldSlug;

    @Column(name = "new_slug", nullable = false, length = 50)
    private String newSlug;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private LocalDateTime changedAt;

    @Column(name = "changed_by", nullable = false, length = 120)
    private String changedBy;

    protected OrganizationSlugChange() {
        // for JPA
    }

    public OrganizationSlugChange(Long organizationId, String oldSlug, String newSlug, String changedBy) {
        this.organizationId = organizationId;
        this.oldSlug = oldSlug;
        this.newSlug = newSlug;
        this.changedBy = changedBy;
        this.changedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public String getOldSlug() {
        return oldSlug;
    }

    public String getNewSlug() {
        return newSlug;
    }

    public LocalDateTime getChangedAt() {
        return changedAt;
    }

    public String getChangedBy() {
        return changedBy;
    }
}
