package com.aulara.session.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Local read-model of a tenant, from {@code organization.*} registry events (Phase 07). Supplies the
 * timezone the today/upcoming/past scopes resolve against.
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

    public String getTimezone() {
        return timezone;
    }

    public String getStatus() {
        return status;
    }
}
