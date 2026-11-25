package com.aulara.course.domain.entity;

import com.aulara.course.domain.enums.CourseStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * A course in the catalogue — the sellable program a student subscribes to (e.g. "English B1"). The
 * when/with-whom of study lives on its {@link Group}s, not here: teacher, capacity and schedule moved to
 * the group so one course can run as several groups at different times. {@code branchId} is a reference to
 * an organization branch (null = org-wide); cross-service ids are plain references, never JPA relationships
 * (blueprint §2.2).
 */
@Entity
@Table(name = "courses")
public class Course {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "branch_id")
    private Long branchId;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CourseStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Course() {
        // for JPA
    }

    public Course(Long organizationId, String name, Long branchId) {
        this.organizationId = organizationId;
        this.name = name;
        this.branchId = branchId;
        this.status = CourseStatus.ACTIVE;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getBranchId() {
        return branchId;
    }

    public CourseStatus getStatus() {
        return status;
    }

    public boolean isArchived() {
        return status == CourseStatus.ARCHIVED;
    }

    public void archive() {
        this.status = CourseStatus.ARCHIVED;
    }

    public void assignBranch(Long branchId) {
        this.branchId = branchId;
    }

    public String getName() {
        return name;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void rename(String name) {
        this.name = name;
    }
}
