package com.aulara.payment.domain.entity;

import com.aulara.payment.domain.enums.PaymentMethod;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "subscription_id", nullable = false)
    private Long subscriptionId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PaymentMethod method;

    @Column(name = "paid_at", nullable = false)
    private LocalDate paidAt;

    @Column(name = "recorded_by_user_id", nullable = false)
    private Long recordedByUserId;

    /**
     * Predates receivables (Phase 19). {@code true} only for rows that existed before the receivables
     * migration — those have no allocations and are excluded from the balance by default. Every payment
     * recorded through the allocation flow is {@code false}.
     */
    @Column(nullable = false)
    private boolean legacy;

    /** The branch that took this payment (Phase 20) — the "recorded-at" attribution for collected-by-branch. */
    @Column(name = "branch_id")
    private Long branchId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Server-clock last-change time (Phase 16) — the checkpoint an offline client syncs against.
     * Only a server clock is safe to compare checkpoints with.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Payment() {
        // for JPA
    }

    public Payment(Long organizationId, Long subscriptionId, Long studentId, BigDecimal amount, PaymentMethod method,
                   LocalDate paidAt, Long recordedByUserId, Long branchId) {
        this.organizationId = organizationId;
        this.subscriptionId = subscriptionId;
        this.studentId = studentId;
        this.amount = amount;
        this.method = method;
        this.paidAt = paidAt;
        this.recordedByUserId = recordedByUserId;
        this.branchId = branchId;
        this.legacy = false;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getSubscriptionId() {
        return subscriptionId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public LocalDate getPaidAt() {
        return paidAt;
    }

    public Long getRecordedByUserId() {
        return recordedByUserId;
    }

    public boolean isLegacy() {
        return legacy;
    }

    public Long getBranchId() {
        return branchId;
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
