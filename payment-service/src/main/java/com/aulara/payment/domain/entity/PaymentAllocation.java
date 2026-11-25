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
 * A signed application of one payment's money to one charge (Phase 19) — the join that turns a bag of
 * charges and a bag of payments into a balance. Rows are <b>append-only</b>: a positive row applies
 * money to a charge; a <b>reversal</b> is a new negative row (never a delete) that points at the row it
 * undoes via {@code reversesAllocationId}. Voiding a charge writes reversals for its allocations, which
 * returns that money to the paying payments as credit-on-account — nothing is destroyed.
 *
 * <p>The net money on a charge is the signed sum of its rows; the money still available on a payment is
 * its amount minus the signed sum of its rows. Those two conservation invariants (never over-cover a
 * charge, never over-draw a payment) are enforced in {@code AllocationService} under the charge's
 * {@code @Version} and a pessimistic lock on the payment; the database guards only that no row is zero.
 */
@Entity
@Table(name = "payment_allocations")
public class PaymentAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "charge_id", nullable = false)
    private Long chargeId;

    /** Signed: positive applies money to the charge, negative reverses a prior application. Never zero. */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "reverses_allocation_id")
    private Long reversesAllocationId;

    @Column(name = "created_by_user_id", nullable = false)
    private Long createdByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected PaymentAllocation() {
        // for JPA
    }

    private PaymentAllocation(Long organizationId, Long paymentId, Long chargeId, BigDecimal amount,
                             Long reversesAllocationId, Long createdByUserId) {
        this.organizationId = organizationId;
        this.paymentId = paymentId;
        this.chargeId = chargeId;
        this.amount = amount;
        this.reversesAllocationId = reversesAllocationId;
        this.createdByUserId = createdByUserId;
        this.createdAt = LocalDateTime.now();
    }

    /** A positive application of {@code amount} from a payment to a charge. */
    public static PaymentAllocation apply(Long organizationId, Long paymentId, Long chargeId,
                                          BigDecimal amount, Long createdByUserId) {
        return new PaymentAllocation(organizationId, paymentId, chargeId, amount, null, createdByUserId);
    }

    /** The negative compensating row that undoes {@code original}, returning its money to the payment. */
    public static PaymentAllocation reversalOf(PaymentAllocation original, Long byUserId) {
        return new PaymentAllocation(original.organizationId, original.paymentId, original.chargeId,
                original.amount.negate(), original.id, byUserId);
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

    public Long getChargeId() {
        return chargeId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Long getReversesAllocationId() {
        return reversesAllocationId;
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
