package com.aulara.organization.domain.entity;

import com.aulara.organization.domain.enums.InvoiceStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * What a centre was billed for a period, and whether it was settled (Phase 17).
 *
 * <p>A record only: Aulara executes no payments, so {@code markPaid} means a platform operator
 * confirmed money arrived out-of-band. The state machine lives in {@link InvoiceStatus}; the entity
 * enforces it so no service path can put an invoice into a state its history does not allow.
 */
@Entity
@Table(name = "invoices")
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    /** The pre-discount price (Phase J); {@code amount = list_amount - discount_amount} always holds. */
    @Column(name = "list_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal listAmount;

    @Column(name = "discount_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal discountAmount;

    /** Why the discount was granted — mandatory whenever there is one, absent otherwise. */
    @Column(name = "discount_reason", length = 500)
    private String discountReason;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private InvoiceStatus status;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(length = 500)
    private String notes;

    @Column(name = "void_reason", length = 500)
    private String voidReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Invoice() {
        // for JPA
    }

    public Invoice(Long organizationId, LocalDate periodStart, LocalDate periodEnd,
                   BigDecimal listAmount, BigDecimal discountAmount, String discountReason,
                   String currency, String notes) {
        this.organizationId = organizationId;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.listAmount = listAmount;
        this.discountAmount = discountAmount != null ? discountAmount : BigDecimal.ZERO;
        this.discountReason = discountReason;
        this.amount = listAmount.subtract(this.discountAmount); // net payable — the invariant, enforced here
        this.currency = currency;
        this.notes = notes;
        this.status = InvoiceStatus.DRAFT;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public LocalDate getPeriodEnd() {
        return periodEnd;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getListAmount() {
        return listAmount;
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

    public InvoiceStatus getStatus() {
        return status;
    }

    public LocalDateTime getIssuedAt() {
        return issuedAt;
    }

    public LocalDateTime getPaidAt() {
        return paidAt;
    }

    public String getNotes() {
        return notes;
    }

    public String getVoidReason() {
        return voidReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void issue() {
        this.status = InvoiceStatus.ISSUED;
        this.issuedAt = LocalDateTime.now();
        touch();
    }

    /** A human confirmed the money arrived; Aulara charged nothing itself. */
    public void markPaid() {
        this.status = InvoiceStatus.PAID;
        this.paidAt = LocalDateTime.now();
        touch();
    }

    /** Voiding always records why — an invoice that vanished unexplained is an audit hole. */
    public void voidInvoice(String reason) {
        this.status = InvoiceStatus.VOID;
        this.voidReason = reason;
        touch();
    }

    private void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
