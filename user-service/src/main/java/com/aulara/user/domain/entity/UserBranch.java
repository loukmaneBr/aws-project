package com.aulara.user.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Scopes a staff/teacher user to a branch. A user with no links has organization-wide access
 * (BUILD_PLAN_V3 Phase 05). {@code branchId} is a logical reference to the control plane's branch.
 */
@Entity
@Table(name = "user_branches",
        uniqueConstraints = @UniqueConstraint(name = "uq_user_branch", columnNames = {"user_id", "branch_id"}))
public class UserBranch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    protected UserBranch() {
        // for JPA
    }

    public UserBranch(Long organizationId, Long userId, Long branchId) {
        this.organizationId = organizationId;
        this.userId = userId;
        this.branchId = branchId;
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

    public Long getBranchId() {
        return branchId;
    }
}
