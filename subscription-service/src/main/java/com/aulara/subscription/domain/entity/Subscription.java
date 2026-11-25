package com.aulara.subscription.domain.entity;

import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.domain.enums.SubscriptionType;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "subscriptions")
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    /** The course this plan entitles the student to (Phase B); NULL on legacy course-agnostic plans. */
    @Column(name = "course_id")
    private Long courseId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SubscriptionType type;

    /** Session count for a PACK; NULL for a time-based MONTHLY plan (Phase D). */
    @Column(name = "total_sessions")
    private Integer totalSessions;

    @Column(name = "used_sessions", nullable = false)
    private Integer usedSessions;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private SubscriptionStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Server-clock last-change time (Phase 16) — the checkpoint an offline client syncs against.
     * Only a server clock is safe to compare checkpoints with.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** Optimistic-lock guard (Phase 13): a stale write loses with a 409, never silently overwrites. */
    @Version
    @Column(nullable = false)
    private Long version;

    protected Subscription() {
        // for JPA
    }

    public Subscription(Long organizationId, Long studentId, Long courseId, SubscriptionType type, Integer totalSessions,
                        LocalDate startDate, LocalDate endDate, BigDecimal price) {
        this.organizationId = organizationId;
        this.studentId = studentId;
        this.courseId = courseId;
        this.type = type;
        this.totalSessions = totalSessions;
        this.usedSessions = 0;
        this.startDate = startDate;
        this.endDate = endDate;
        this.price = price;
        this.status = SubscriptionStatus.ACTIVE;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public Long getCourseId() {
        return courseId;
    }

    public SubscriptionType getType() {
        return type;
    }

    public Integer getTotalSessions() {
        return totalSessions;
    }

    public Integer getUsedSessions() {
        return usedSessions;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public SubscriptionStatus getStatus() {
        return status;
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

    public Long getVersion() {
        return version;
    }

    public int sessionsLeft() {
        return totalSessions == null ? 0 : Math.max(totalSessions - usedSessions, 0);
    }

    public void consumeOneSession() {
        this.usedSessions = this.usedSessions + 1;
    }

    /**
     * Gives one consumed session back (an attendance correction, Phase 15). Refuses to go below zero
     * — a pack can never owe sessions — and reports whether it applied so the caller can park the
     * anomaly rather than silently corrupting the balance.
     *
     * @return {@code true} if a session was refunded; {@code false} if none was consumed to refund.
     */
    public boolean releaseOneSession() {
        if (this.usedSessions <= 0) {
            return false;
        }
        this.usedSessions = this.usedSessions - 1;
        return true;
    }

    /** Whether one more session can be deducted without exceeding what the pack holds. */
    public boolean hasRoomToConsume() {
        return this.totalSessions != null && this.usedSessions < this.totalSessions;
    }

    /** Applied only by the lifecycle engine — status is derived, never set by clients. */
    public void applyStatus(SubscriptionStatus status) {
        this.status = status;
    }
}
