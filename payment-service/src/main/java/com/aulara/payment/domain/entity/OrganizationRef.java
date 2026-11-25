package com.aulara.payment.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Local read-model of a tenant, maintained from {@code organization.*} registry events (L11). Only the
 * timezone is consumed here — payment-service derives "today" in the org's own zone when judging charge
 * overdue/aging, a payment's not-in-the-future rule, and the receipt-number year — but the full row is
 * kept to match the registry contract and allow reuse.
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
