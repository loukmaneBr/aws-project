package com.aulara.session.domain.entity;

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

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * A weekly recurrence template (Phase 22, ADR-007's anti-RRULE model). It describes a class that meets on
 * one weekday at a time, and the generator materializes it into ordinary {@link Session} rows N weeks
 * ahead. The template is the intent; the generated sessions are the real, indistinguishable-from-manual
 * obligations. Teacher and branch default from the course; the teacher is overridable, the room optional.
 */
@Entity
@Table(name = "schedule_templates")
public class ScheduleTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "course_id", nullable = false)
    private Long courseId; // denormalized from the group (so the materializer sets a session's course_id)

    @Column(name = "group_id", nullable = false)
    private Long groupId; // the scheduled cohort this template generates sessions for

    @Column(name = "teacher_id", nullable = false)
    private Long teacherId;

    @Column(name = "room_id")
    private Long roomId;

    @Column(name = "branch_id")
    private Long branchId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private DayOfWeek weekday;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "duration_minutes", nullable = false)
    private Integer durationMinutes;

    @Column(name = "active_from", nullable = false)
    private LocalDate activeFrom;

    @Column(name = "active_until")
    private LocalDate activeUntil;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_by_user_id", nullable = false)
    private Long createdByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ScheduleTemplate() {
        // for JPA
    }

    public ScheduleTemplate(Long organizationId, Long courseId, Long groupId, Long teacherId, Long roomId, Long branchId,
                            DayOfWeek weekday, LocalTime startTime, Integer durationMinutes,
                            LocalDate activeFrom, LocalDate activeUntil, Long createdByUserId) {
        this.organizationId = organizationId;
        this.courseId = courseId;
        this.groupId = groupId;
        this.teacherId = teacherId;
        this.roomId = roomId;
        this.branchId = branchId;
        this.weekday = weekday;
        this.startTime = startTime;
        this.durationMinutes = durationMinutes;
        this.activeFrom = activeFrom;
        this.activeUntil = activeUntil;
        this.active = true;
        this.createdByUserId = createdByUserId;
    }

    public void update(Long teacherId, Long roomId, DayOfWeek weekday, LocalTime startTime,
                       Integer durationMinutes, LocalDate activeFrom, LocalDate activeUntil, boolean active) {
        this.teacherId = teacherId;
        this.roomId = roomId;
        this.weekday = weekday;
        this.startTime = startTime;
        this.durationMinutes = durationMinutes;
        this.activeFrom = activeFrom;
        this.activeUntil = activeUntil;
        this.active = active;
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

    public Long getTeacherId() {
        return teacherId;
    }

    public Long getRoomId() {
        return roomId;
    }

    public Long getBranchId() {
        return branchId;
    }

    public DayOfWeek getWeekday() {
        return weekday;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public LocalDate getActiveFrom() {
        return activeFrom;
    }

    public LocalDate getActiveUntil() {
        return activeUntil;
    }

    public boolean isActive() {
        return active;
    }

    public Long getCreatedByUserId() {
        return createdByUserId;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
