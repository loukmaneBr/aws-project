package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * One thing the platform operator did (V17). A global catalog row: no tenant context, no row-level security, and
 * never tenant PII, only who acted, what they did, and to which school (id and slug at the time).
 */
@Entity
@Table(name = "platform_audit_log")
public class PlatformAuditEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private LocalDateTime occurredAt;

    @Column(nullable = false, length = 120)
    private String actor;

    @Column(nullable = false, length = 120)
    private String action;

    /** The school the operator acted on. A target, not an owner: this log outlives the school it describes. */
    @Column(name = "target_organization_id")
    private Long targetOrganizationId;

    @Column(name = "organization_slug", length = 50)
    private String organizationSlug;

    @Column(length = 1000)
    private String summary;

    protected PlatformAuditEntry() {
        // for JPA
    }

    public PlatformAuditEntry(String actor, String action, Long organizationId, String organizationSlug, String summary) {
        this.occurredAt = LocalDateTime.now();
        this.actor = actor;
        this.action = action.length() > 120 ? action.substring(0, 120) : action;
        this.targetOrganizationId = organizationId;
        this.organizationSlug = organizationSlug;
        this.summary = summary == null ? null : (summary.length() > 1000 ? summary.substring(0, 1000) : summary);
    }

    public Long getId() {
        return id;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }

    public String getActor() {
        return actor;
    }

    public String getAction() {
        return action;
    }

    public Long getOrganizationId() {
        return targetOrganizationId;
    }

    public String getOrganizationSlug() {
        return organizationSlug;
    }

    public String getSummary() {
        return summary;
    }
}
