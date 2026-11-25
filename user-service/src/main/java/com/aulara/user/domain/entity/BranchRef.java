package com.aulara.user.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Local read-model of a branch, maintained from {@code branch.*} registry events (Phase 05), so
 * branch assignments validate without a call to the control plane. {@code id} mirrors the
 * authoritative branch id.
 */
@Entity
@Table(name = "branches_ref")
public class BranchRef {

    @Id
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected BranchRef() {
        // for JPA
    }

    public BranchRef(Long id, Long organizationId, String name, boolean active) {
        this.id = id;
        this.organizationId = organizationId;
        this.name = name;
        this.active = active;
        this.updatedAt = LocalDateTime.now();
    }

    public void update(String name, boolean active) {
        this.name = name;
        this.active = active;
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }
}
