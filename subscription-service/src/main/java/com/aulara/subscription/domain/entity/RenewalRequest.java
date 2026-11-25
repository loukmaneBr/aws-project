package com.aulara.subscription.domain.entity;

import com.aulara.subscription.domain.enums.RenewalStatus;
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
 * A parent/student's ask that only an admin decision fulfils. Two shapes share this queue:
 * a RENEWAL points at an existing {@code subscriptionId}; a FIRST_PLAN (no subscription yet) names the
 * target {@code studentId}/{@code courseId} and the admin supplies the plan details at approval.
 */
@Entity
@Table(name = "renewal_requests")
public class RenewalRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    /** Set for a RENEWAL; null for a FIRST_PLAN (no plan exists to point at yet). */
    @Column(name = "subscription_id")
    private Long subscriptionId;

    /** Set for a FIRST_PLAN; null for a RENEWAL (derived from the subscription). */
    @Column(name = "student_id")
    private Long studentId;

    /** Set for a FIRST_PLAN; null for a RENEWAL (derived from the subscription). */
    @Column(name = "course_id")
    private Long courseId;

    @Column(name = "requested_by_user_id", nullable = false)
    private Long requestedByUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RenewalStatus status;

    @Column(name = "reviewed_by_user_id")
    private Long reviewedByUserId;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected RenewalRequest() {
        // for JPA
    }

    /** RENEWAL of an existing plan. */
    public RenewalRequest(Long organizationId, Long subscriptionId, Long requestedByUserId) {
        this.organizationId = organizationId;
        this.subscriptionId = subscriptionId;
        this.requestedByUserId = requestedByUserId;
        this.status = RenewalStatus.PENDING;
        this.createdAt = LocalDateTime.now();
    }

    /** FIRST_PLAN for a course the student has no subscription for; the admin fills the plan at approval. */
    public RenewalRequest(Long organizationId, Long studentId, Long courseId, Long requestedByUserId) {
        this.organizationId = organizationId;
        this.studentId = studentId;
        this.courseId = courseId;
        this.requestedByUserId = requestedByUserId;
        this.status = RenewalStatus.PENDING;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getSubscriptionId() {
        return subscriptionId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public Long getCourseId() {
        return courseId;
    }

    /** A first-plan ask carries no subscription to renew — the admin creates a brand-new plan. */
    public boolean isFirstPlan() {
        return subscriptionId == null;
    }

    public Long getRequestedByUserId() {
        return requestedByUserId;
    }

    public RenewalStatus getStatus() {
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

    public void approve(Long adminUserId) {
        this.status = RenewalStatus.APPROVED;
        this.reviewedByUserId = adminUserId;
        this.reviewedAt = LocalDateTime.now();
    }

    public void reject(Long adminUserId) {
        this.status = RenewalStatus.REJECTED;
        this.reviewedByUserId = adminUserId;
        this.reviewedAt = LocalDateTime.now();
    }
}
