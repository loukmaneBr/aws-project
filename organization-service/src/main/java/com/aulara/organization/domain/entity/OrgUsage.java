package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** The reported active-student usage for an org (Phase 18); reconciliation is its authority. */
@Entity
@Table(name = "org_usage")
public class OrgUsage {

    @Id
    @Column(name = "organization_id")
    private Long organizationId;

    @Column(name = "active_students", nullable = false)
    private int activeStudents;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected OrgUsage() {
    }

    public OrgUsage(Long organizationId, int activeStudents) {
        this.organizationId = organizationId;
        this.activeStudents = activeStudents;
        this.updatedAt = LocalDateTime.now();
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public int getActiveStudents() {
        return activeStudents;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setActiveStudents(int activeStudents) {
        this.activeStudents = activeStudents;
        this.updatedAt = LocalDateTime.now();
    }
}
