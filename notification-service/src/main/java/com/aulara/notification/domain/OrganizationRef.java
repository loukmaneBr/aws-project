package com.aulara.notification.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * Local read-model of a tenant, from {@code organization.*} registry events (Phase 24). Supplies the
 * organization's display name for the email header — so notification-service names the sender org
 * without a synchronous call to the control plane (its one deliberate outbound dependency stays
 * user-service; org identity arrives by event).
 */
@Document(collection = "organizations_ref")
public class OrganizationRef {

    @Id
    private Long id;
    private String slug;
    private String name;
    private LocalDateTime updatedAt;

    protected OrganizationRef() {
        // for the mapping framework
    }

    public OrganizationRef(Long id, String slug, String name) {
        this.id = id;
        this.slug = slug;
        this.name = name;
        this.updatedAt = LocalDateTime.now();
    }

    public void update(String slug, String name) {
        this.slug = slug;
        this.name = name;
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
}
