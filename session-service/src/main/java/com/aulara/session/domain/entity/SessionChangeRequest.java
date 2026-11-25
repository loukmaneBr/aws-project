package com.aulara.session.domain.entity;

import com.aulara.session.domain.enums.ChangeRequestStatus;
import com.aulara.session.domain.enums.ChangeRequestType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** A teacher's request to cancel/reschedule a session; only an admin decision mutates the session. */
@Entity
@Table(name = "session_change_requests")
public class SessionChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "requested_by_user_id", nullable = false)
    private Long requestedByUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private ChangeRequestType type;

    @Column(name = "proposed_start_time")
    private LocalDateTime proposedStartTime;

    /** The proposed substitute teacher for a SUBSTITUTION request (Phase 23). */
    @Column(name = "proposed_teacher_id")
    private Long proposedTeacherId;

    @Column(columnDefinition = "text")
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ChangeRequestStatus status;

    @Column(name = "reviewed_by_user_id")
    private Long reviewedByUserId;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected SessionChangeRequest() {
        // for JPA
    }

    public SessionChangeRequest(Long organizationId, Long sessionId, Long requestedByUserId,
                                ChangeRequestType type, LocalDateTime proposedStartTime, Long proposedTeacherId,
                                String note) {
        this.organizationId = organizationId;
        this.sessionId = sessionId;
        this.requestedByUserId = requestedByUserId;
        this.type = type;
        this.proposedStartTime = proposedStartTime;
        this.proposedTeacherId = proposedTeacherId;
        this.note = note;
        this.status = ChangeRequestStatus.PENDING;
        this.createdAt = LocalDateTime.now();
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

    public Long getRequestedByUserId() {
        return requestedByUserId;
    }

    public ChangeRequestType getType() {
        return type;
    }

    public LocalDateTime getProposedStartTime() {
        return proposedStartTime;
    }

    public Long getProposedTeacherId() {
        return proposedTeacherId;
    }

    public String getNote() {
        return note;
    }

    public ChangeRequestStatus getStatus() {
        return status;
    }

    public Long getReviewedByUserId() {
        return reviewedByUserId;
    }

    public LocalDateTime getReviewedAt() {
        return reviewedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public boolean isPending() {
        return status == ChangeRequestStatus.PENDING;
    }

    public void decide(ChangeRequestStatus decision, Long adminUserId) {
        this.status = decision;
        this.reviewedByUserId = adminUserId;
        this.reviewedAt = LocalDateTime.now();
    }
}
