package com.aulara.session.domain.entity;

import com.aulara.session.domain.enums.AttendanceStatus;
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

import java.time.LocalDateTime;

/** One student's attendance for one session. {@code status} is null until the teacher marks it. */
@Entity
@Table(name = "attendance_records")
public class AttendanceRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private AttendanceStatus status;

    @Column(name = "marked_by_user_id")
    private Long markedByUserId;

    @Column(name = "marked_at")
    private LocalDateTime markedAt;

    /**
     * When the attendance actually happened, per the client (Phase 13). Distinct from {@code markedAt}
     * (server record time) so an offline mark preserves the real time it was taken; defaults to the
     * server time when the client supplies none.
     */
    @Column(name = "occurred_at")
    private LocalDateTime occurredAt;

    /**
     * Server-clock last-change time (Phase 16) — the checkpoint an offline client syncs against.
     * Distinct from {@code occurredAt} (client time, a fact about the world) and {@code markedAt}:
     * only a server clock is safe to compare checkpoints with.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected AttendanceRecord() {
        // for JPA
    }

    public AttendanceRecord(Long organizationId, Long sessionId, Long studentId) {
        this.organizationId = organizationId;
        this.sessionId = sessionId;
        this.studentId = studentId;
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

    public Long getStudentId() {
        return studentId;
    }

    public AttendanceStatus getStatus() {
        return status;
    }

    public Long getMarkedByUserId() {
        return markedByUserId;
    }

    public LocalDateTime getMarkedAt() {
        return markedAt;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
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

    public void mark(AttendanceStatus status, Long markedByUserId, LocalDateTime occurredAt) {
        this.status = status;
        this.markedByUserId = markedByUserId;
        this.markedAt = LocalDateTime.now();
        this.occurredAt = occurredAt != null ? occurredAt : this.markedAt;
    }
}
