package com.aulara.payment.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * An issued receipt (Phase 20): a <b>fact, not a view</b>. Its {@code number} is assigned once from the
 * per-org counter and its {@code snapshot} freezes the money picture at issue time, so a reprint is
 * byte-for-byte identical forever — even after later voids or allocations change the live balance. The
 * row is never updated: one receipt per payment ({@code payment_id} unique), immutable once written.
 *
 * <p>{@code amount}, {@code studentId} and {@code branchId} are denormalized from the payment so the
 * finance aggregates (Σ receipts, family scoping, per-branch) never have to re-open the JSON snapshot.
 */
@Entity
@Table(name = "receipts")
public class Receipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Column(nullable = false, length = 40)
    private String number;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "branch_id")
    private Long branchId;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private LocalDateTime issuedAt;

    /** Immutable JSON: the payment, its allocations, and org identity as they stood at issue time. */
    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String snapshot;

    protected Receipt() {
        // for JPA
    }

    public Receipt(Long organizationId, Long paymentId, Long studentId, String number, BigDecimal amount,
                   Long branchId, LocalDateTime issuedAt, String snapshot) {
        this.organizationId = organizationId;
        this.paymentId = paymentId;
        this.studentId = studentId;
        this.number = number;
        this.amount = amount;
        this.branchId = branchId;
        this.issuedAt = issuedAt;
        this.snapshot = snapshot;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public Long getStudentId() {
        return studentId;
    }

    public String getNumber() {
        return number;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Long getBranchId() {
        return branchId;
    }

    public LocalDateTime getIssuedAt() {
        return issuedAt;
    }

    public String getSnapshot() {
        return snapshot;
    }

    @PrePersist
    void onCreate() {
        if (this.issuedAt == null) {
            this.issuedAt = LocalDateTime.now();
        }
    }
}
