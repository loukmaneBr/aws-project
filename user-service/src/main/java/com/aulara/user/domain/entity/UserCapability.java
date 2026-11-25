package com.aulara.user.domain.entity;

import com.aulara.common.security.Capability;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Grants a staff/teacher user one delegable write {@link Capability} (Phase K). OWNER/ORG_ADMIN carry
 * no rows — they hold every capability implicitly. Like {@code user_branches} it is an RBAC map, not
 * row-secured, but tenant-scoped so offboarding export/purge sweep it.
 */
@Entity
@Table(name = "user_capabilities",
        uniqueConstraints = @UniqueConstraint(name = "uq_user_capability", columnNames = {"user_id", "capability"}))
public class UserCapability {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private Capability capability;

    protected UserCapability() {
        // for JPA
    }

    public UserCapability(Long organizationId, Long userId, Capability capability) {
        this.organizationId = organizationId;
        this.userId = userId;
        this.capability = capability;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getUserId() {
        return userId;
    }

    public Capability getCapability() {
        return capability;
    }
}
