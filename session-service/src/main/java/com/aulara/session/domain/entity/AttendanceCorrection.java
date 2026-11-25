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
import java.util.UUID;

/**
 * One audited change to a finalized attendance record (Phase 15). Append-only: the original
 * {@link AttendanceRecord} is never overwritten, so the trail always shows what was first recorded,
 * what it became, who changed it, when, and why. The <em>effective</em> status is derived — the latest
 * correction wins.
 */
@Entity
@Table(name = "attendance_corrections")
public class AttendanceCorrection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Client-supplied op id; also the AttendanceCorrected event id, so replays dedupe naturally. */
    @Column(name = "correction_id", nullable = false)
    private UUID correctionId;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    /** The status this correction replaced — null when the student had been left unmarked. */
    @Enumerated(EnumType.STRING)
    @Column(name = "old_status", length = 10)
    private AttendanceStatus oldStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", nullable = false, length = 10)
    private AttendanceStatus newStatus;

    /** Mandatory audit detail — internal only, never surfaced to guardians. */
    @Column(nullable = false)
    private String reason;

    @Column(name = "corrected_by_user_id", nullable = false)
    private Long correctedByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Server-clock last-change time (Phase 16) — the checkpoint an offline client syncs against.
     * Only a server clock is safe to compare checkpoints with.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected AttendanceCorrection() {
        // for JPA
    }

    public AttendanceCorrection(UUID correctionId, Long organizationId, Long sessionId, Long studentId,
                                AttendanceStatus oldStatus, AttendanceStatus newStatus, String reason,
                                Long correctedByUserId) {
        this.correctionId = correctionId;
        this.organizationId = organizationId;
        this.sessionId = sessionId;
        this.studentId = studentId;
        this.oldStatus = oldStatus;
        this.newStatus = newStatus;
        this.reason = reason;
        this.correctedByUserId = correctedByUserId;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public UUID getCorrectionId() {
        return correctionId;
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

    public AttendanceStatus getOldStatus() {
        return oldStatus;
    }

    public AttendanceStatus getNewStatus() {
        return newStatus;
    }

    public String getReason() {
        return reason;
    }

    public Long getCorrectedByUserId() {
        return correctedByUserId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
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
}
