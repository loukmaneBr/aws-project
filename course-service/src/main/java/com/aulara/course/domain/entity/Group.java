package com.aulara.course.domain.entity;

import com.aulara.course.domain.enums.GroupStatus;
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
 * A specific scheduled cohort of a {@link Course} — "English B1 · Group A, Mon 18:00, teacher Ahmed". One
 * course can run as several groups at different times with different teachers; the course is what the
 * student buys (the subscription stays course-level), the group is when and with whom they study.
 *
 * <p>Teacher, capacity and (via session-service schedule templates) the schedule live here, not on the
 * course. {@code teacherId} is a plain reference to a user-service user id; {@code branchId} is denormalized
 * from the course at creation (null = org-wide), the same way sessions denormalize their branch.
 */
@Entity
@Table(name = "groups")
public class Group {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(nullable = false)
    private String name;

    @Column(name = "teacher_id", nullable = false)
    private Long teacherId;

    @Column(nullable = false)
    private Integer capacity;

    @Column(name = "branch_id")
    private Long branchId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private GroupStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Group() {
        // for JPA
    }

    public Group(Long organizationId, Long courseId, String name, Long teacherId, Integer capacity, Long branchId) {
        this.organizationId = organizationId;
        this.courseId = courseId;
        this.name = name;
        this.teacherId = teacherId;
        this.capacity = capacity;
        this.branchId = branchId;
        this.status = GroupStatus.ACTIVE;
        this.createdAt = LocalDateTime.now();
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

    public String getName() {
        return name;
    }

    public Long getTeacherId() {
        return teacherId;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public Long getBranchId() {
        return branchId;
    }

    public GroupStatus getStatus() {
        return status;
    }

    public boolean isArchived() {
        return status == GroupStatus.ARCHIVED;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void rename(String name) {
        this.name = name;
    }

    public void assignTeacher(Long teacherId) {
        this.teacherId = teacherId;
    }

    public void changeCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public void archive() {
        this.status = GroupStatus.ARCHIVED;
    }
}
