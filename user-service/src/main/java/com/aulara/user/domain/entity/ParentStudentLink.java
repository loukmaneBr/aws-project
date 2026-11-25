package com.aulara.user.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

/**
 * Guardian relationship: many-to-many between PARENT and STUDENT users. Every minor student must
 * hold at least one link (enforced at creation, spec §5.3); a child may have several guardians.
 */
@Entity
@Table(name = "parent_student_links",
        uniqueConstraints = @UniqueConstraint(name = "uq_parent_student",
                columnNames = {"parent_user_id", "student_user_id"}))
public class ParentStudentLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "parent_user_id", nullable = false)
    private Long parentUserId;

    @Column(name = "student_user_id", nullable = false)
    private Long studentUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected ParentStudentLink() {
        // for JPA
    }

    public ParentStudentLink(Long organizationId, Long parentUserId, Long studentUserId) {
        this.organizationId = organizationId;
        this.parentUserId = parentUserId;
        this.studentUserId = studentUserId;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getParentUserId() {
        return parentUserId;
    }

    public Long getStudentUserId() {
        return studentUserId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
