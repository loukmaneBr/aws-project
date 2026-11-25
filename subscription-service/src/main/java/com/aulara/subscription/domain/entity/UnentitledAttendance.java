package com.aulara.subscription.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * A persistent record of a PRESENT mark the plan could not cover (Phase C) — the admin "à traiter"
 * queue. Written by the attendance consumer when it flags {@code attendance.unentitled}; an admin marks
 * it resolved once they have billed it or corrected the record.
 */
@Entity
@Table(name = "unentitled_attendance")
public class UnentitledAttendance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "course_id")
    private Long courseId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Column(nullable = false, length = 20)
    private String reason;

    @Column(name = "flagged_at", nullable = false, updatable = false)
    private LocalDateTime flaggedAt;

    @Column(nullable = false)
    private boolean resolved;

    protected UnentitledAttendance() {
        // for JPA
    }

    public UnentitledAttendance(Long organizationId, Long sessionId, Long courseId, Long studentId, String reason) {
        this.organizationId = organizationId;
        this.sessionId = sessionId;
        this.courseId = courseId;
        this.studentId = studentId;
        this.reason = reason;
        this.flaggedAt = LocalDateTime.now();
        this.resolved = false;
    }

    public void resolve() {
        this.resolved = true;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public Long getCourseId() {
        return courseId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public String getReason() {
        return reason;
    }

    public LocalDateTime getFlaggedAt() {
        return flaggedAt;
    }

    public boolean isResolved() {
        return resolved;
    }
}
