package com.aulara.subscription.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

/** Idempotency marker: one processed attendance per (session, student), at-least-once safe. */
@Entity
@Table(name = "processed_attendance",
        uniqueConstraints = @UniqueConstraint(name = "uq_processed_attendance",
                columnNames = {"session_id", "student_id"}))
public class ProcessedAttendance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    /**
     * The subscription this attendance was deducted from, when it consumed one (Phase 15). A later
     * correction refunds to <em>this</em> pack rather than to whatever plan is current — otherwise a
     * renewal between the mark and the correction would send the refund to the wrong pack. Null when
     * nothing was deducted (ABSENT/LATE) or for rows written before Phase 15.
     */
    @Column(name = "subscription_id")
    private Long subscriptionId;

    @Column(name = "processed_at", nullable = false, updatable = false)
    private LocalDateTime processedAt;

    protected ProcessedAttendance() {
        // for JPA
    }

    public ProcessedAttendance(Long organizationId, Long sessionId, Long studentId) {
        this.organizationId = organizationId;
        this.sessionId = sessionId;
        this.studentId = studentId;
        this.processedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public Long getSubscriptionId() {
        return subscriptionId;
    }

    /** Records which pack the session was taken from, so a correction can give it back correctly. */
    public void deductedFrom(Long subscriptionId) {
        this.subscriptionId = subscriptionId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public LocalDateTime getProcessedAt() {
        return processedAt;
    }
}
