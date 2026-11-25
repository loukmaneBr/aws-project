package com.aulara.payment.domain.entity;

import com.aulara.payment.domain.enums.ChargeType;
import com.aulara.payment.domain.enums.InstallmentCadence;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A schedule that generates N ordinary {@link Charge}s at plan-creation time (Phase 19). The plan is a
 * record of intent; the charges it spawns are the real obligations. The generation guarantees the
 * money invariant <b>total == Σ(generated charges)</b> exactly — the last installment absorbs the
 * rounding remainder so no cent is created or lost by the split.
 */
@Entity
@Table(name = "installment_plans")
public class InstallmentPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "charge_type", nullable = false, length = 15)
    private ChargeType chargeType;

    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "installment_count", nullable = false)
    private Integer installmentCount;

    @Column(name = "first_due_date", nullable = false)
    private LocalDate firstDueDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private InstallmentCadence cadence;

    @Column(name = "created_by_user_id", nullable = false)
    private Long createdByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected InstallmentPlan() {
        // for JPA
    }

    public InstallmentPlan(Long organizationId, Long studentId, ChargeType chargeType, BigDecimal totalAmount,
                           Integer installmentCount, LocalDate firstDueDate, InstallmentCadence cadence,
                           Long createdByUserId) {
        this.organizationId = organizationId;
        this.studentId = studentId;
        this.chargeType = chargeType;
        this.totalAmount = totalAmount;
        this.installmentCount = installmentCount;
        this.firstDueDate = firstDueDate;
        this.cadence = cadence;
        this.createdByUserId = createdByUserId;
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

    public ChargeType getChargeType() {
        return chargeType;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public Integer getInstallmentCount() {
        return installmentCount;
    }

    public LocalDate getFirstDueDate() {
        return firstDueDate;
    }

    public InstallmentCadence getCadence() {
        return cadence;
    }

    public Long getCreatedByUserId() {
        return createdByUserId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
    }
}
