package com.aulara.user.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Local read-model of a tenant, maintained from {@code organization.*} registry events (Phase 03).
 * Lets user-service resolve an organization's slug / status / timezone without a runtime call to
 * the control plane. {@code id} mirrors the authoritative organization id (no local generation).
 */
@Entity
@Table(name = "organizations_ref")
public class OrganizationRef {

    @Id
    private Long id;

    @Column(nullable = false, length = 50)
    private String slug;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Column(nullable = false, length = 12)
    private String status;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected OrganizationRef() {
        // for JPA
    }

    public OrganizationRef(Long id, String slug, String name, String timezone, String status) {
        this.id = id;
        this.slug = slug;
        this.name = name;
        this.timezone = timezone;
        this.status = status;
        this.updatedAt = LocalDateTime.now();
    }

    public void update(String slug, String name, String timezone, String status) {
        this.slug = slug;
        this.name = name;
        this.timezone = timezone;
        this.status = status;
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public String getName() {
        return name;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getStatus() {
        return status;
    }
}
