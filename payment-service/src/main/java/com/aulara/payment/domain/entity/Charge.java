package com.aulara.payment.domain.entity;

import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.domain.enums.ChargeType;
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

/**
 * One receivable: money a student owes for a registration, tuition, pack, or other item (Phase 19).
 *
 * <p>The charge's {@link ChargeStatus} is <b>derived</b>, never stored — {@link #statusGiven} computes
 * it from the payable, the money allocated to the charge, and the date, so the status can never drift
 * from the allocations that define it. The single stored piece of lifecycle is the {@code voided} flag:
 * a void is a recorded compensating decision (with a reason and an actor), not a function of money.
 *
 * <p>An issue-time discount lowers what the family owes ({@link #payable()} = amount − discount). The
 * discount's {@code reason} is internal and never leaves the admin view — it is absent from the
 * parent-facing balance and from the {@code charge.created} event.
 */
@Entity
@Table(name = "charges")
public class Charge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "charge_type", nullable = false, length = 15)
    private ChargeType type;

    /** Gross price before any discount. */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "discount_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal discountAmount;

    /** Internal justification for the discount; never shown to a parent. */
    @Column(name = "discount_reason")
    private String discountReason;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(nullable = false)
    private boolean voided;

    @Column(name = "void_reason")
    private String voidReason;

    @Column(name = "voided_by_user_id")
    private Long voidedByUserId;

    @Column(name = "voided_at")
    private LocalDateTime voidedAt;

    @Column(name = "installment_plan_id")
    private Long installmentPlanId;

    @Column(name = "installment_number")
    private Integer installmentNumber;

    /** The branch that issued this charge (Phase 20) — the "recorded-at" attribution for finance-by-branch. */
    @Column(name = "branch_id")
    private Long branchId;

    /** The lesson plan that spawned this charge (Phase A); NULL for manual and installment charges. */
    @Column(name = "subscription_id")
    private Long subscriptionId;

    @Column(name = "created_by_user_id", nullable = false)
    private Long createdByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Server-clock last-change time (Phase 16) — the checkpoint an offline client syncs against. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Optimistic-lock guard (Phase 13 pattern): two allocations racing on the same charge cannot both
     * commit — the loser gets a 409, never a silently double-counted charge.
     */
    @Version
    @Column(nullable = false)
    private Long version;

    protected Charge() {
        // for JPA
    }

    public Charge(Long organizationId, Long studentId, ChargeType type, BigDecimal amount,
                  BigDecimal discountAmount, String discountReason, String currency, LocalDate dueDate,
                  Long installmentPlanId, Integer installmentNumber, Long createdByUserId, Long branchId,
                  Long subscriptionId) {
        this.organizationId = organizationId;
        this.studentId = studentId;
        this.type = type;
        this.amount = amount;
        this.discountAmount = discountAmount != null ? discountAmount : BigDecimal.ZERO;
        this.discountReason = discountReason;
        this.currency = currency;
        this.dueDate = dueDate;
        this.installmentPlanId = installmentPlanId;
        this.installmentNumber = installmentNumber;
        this.createdByUserId = createdByUserId;
        this.branchId = branchId;
        this.subscriptionId = subscriptionId;
        this.voided = false;
        this.createdAt = LocalDateTime.now();
    }

    /** What the family actually owes on this charge: gross minus the issue-time discount. */
    public BigDecimal payable() {
        return amount.subtract(discountAmount);
    }

    /**
     * The derived status given how much has been allocated to this charge and the reference date.
     * OVERDUE outranks OPEN/PARTIAL: a past-due charge with anything still outstanding reads as overdue
     * so it surfaces on the debtors feed, whatever fraction has been paid.
     */
    public ChargeStatus statusGiven(BigDecimal covered, LocalDate today) {
        if (voided) {
            return ChargeStatus.VOID;
        }
        BigDecimal payable = payable();
        if (covered.compareTo(payable) >= 0) {
            return ChargeStatus.PAID;
        }
        if (today.isAfter(dueDate)) {
            return ChargeStatus.OVERDUE;
        }
        return covered.signum() > 0 ? ChargeStatus.PARTIAL : ChargeStatus.OPEN;
    }

    /** Records the void as a compensating decision (the allocation reversals are written separately). */
    public void voidCharge(String reason, Long byUserId, LocalDateTime at) {
        this.voided = true;
        this.voidReason = reason;
        this.voidedByUserId = byUserId;
        this.voidedAt = at;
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

    public ChargeType getType() {
        return type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public String getDiscountReason() {
        return discountReason;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public boolean isVoided() {
        return voided;
    }

    public String getVoidReason() {
        return voidReason;
    }

    public Long getVoidedByUserId() {
        return voidedByUserId;
    }

    public LocalDateTime getVoidedAt() {
        return voidedAt;
    }

    public Long getInstallmentPlanId() {
        return installmentPlanId;
    }

    public Integer getInstallmentNumber() {
        return installmentNumber;
    }

    public Long getBranchId() {
        return branchId;
    }

    public Long getSubscriptionId() {
        return subscriptionId;
    }

    public Long getCreatedByUserId() {
        return createdByUserId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    /** Maintained by JPA rather than by call sites, so no write path can forget it. */
    @PrePersist
    @PreUpdate
    void touchUpdatedAt() {
        this.updatedAt = LocalDateTime.now();
    }
}
