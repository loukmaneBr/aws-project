package com.aulara.course.domain.entity;

import com.aulara.course.domain.enums.EnrollmentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.LocalDateTime;

/**
 * Student ↔ group membership. A student enrols in a specific {@link Group}; {@code courseId} is denormalized
 * from that group so entitlement reads and the usage events stay course-based (the subscription is
 * course-level). Capacity counts ACTIVE rows per group; withdrawal keeps history.
 */
@Entity
@Table(name = "enrollments")
public class Enrollment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private EnrollmentStatus status;

    @Column(name = "enrolled_at", nullable = false, updatable = false)
    private LocalDateTime enrolledAt;

    /**
     * Server-clock last-change time (Phase 16) — the checkpoint an offline client syncs against.
     * Only a server clock is safe to compare checkpoints with.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** Optimistic-lock guard (Phase 13): concurrent roster edits produce one winner and one 409. */
    @Version
    @Column(nullable = false)
    private Long version;

    protected Enrollment() {
        // for JPA
    }

    public Enrollment(Long organizationId, Long courseId, Long groupId, Long studentId) {
        this.organizationId = organizationId;
        this.courseId = courseId;
        this.groupId = groupId;
        this.studentId = studentId;
        this.status = EnrollmentStatus.ACTIVE;
        this.enrolledAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getCourseId() {
        return courseId;
    }

    public Long getGroupId() {
        return groupId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public EnrollmentStatus getStatus() {
        return status;
    }

    public LocalDateTime getEnrolledAt() {
        return enrolledAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /** Maintained by JPA rather than by call sites, so no write path can forget it. */
    @PrePersist
    @PreUpdate
    void touchUpdatedAt() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getVersion() {
        return version;
    }

    public void withdraw() {
        this.status = EnrollmentStatus.WITHDRAWN;
    }
}
