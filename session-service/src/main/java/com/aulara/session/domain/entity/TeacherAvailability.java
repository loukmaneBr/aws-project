package com.aulara.session.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalTime;

/**
 * One weekly working-hours window for a teacher (Phase L): "Mondays 09:00–12:00". The scheduler can
 * require a session to fall within one of a teacher's windows, when enforcement is enabled. A teacher
 * with no windows is unconstrained. {@code branchId} is an optional hint (the window applies at one
 * branch); it does not gate on its own.
 */
@Entity
@Table(name = "teacher_availability")
public class TeacherAvailability {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "teacher_user_id", nullable = false)
    private Long teacherUserId;

    /** ISO-8601 day: 1 = Monday … 7 = Sunday (matches {@link java.time.DayOfWeek#getValue()}). */
    @Column(name = "day_of_week", nullable = false)
    private Integer dayOfWeek;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "branch_id")
    private Long branchId;

    protected TeacherAvailability() {
        // for JPA
    }

    public TeacherAvailability(Long organizationId, Long teacherUserId, Integer dayOfWeek,
                               LocalTime startTime, LocalTime endTime, Long branchId) {
        this.organizationId = organizationId;
        this.teacherUserId = teacherUserId;
        this.dayOfWeek = dayOfWeek;
        this.startTime = startTime;
        this.endTime = endTime;
        this.branchId = branchId;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getTeacherUserId() {
        return teacherUserId;
    }

    public Integer getDayOfWeek() {
        return dayOfWeek;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public LocalTime getEndTime() {
        return endTime;
    }

    public Long getBranchId() {
        return branchId;
    }
}
