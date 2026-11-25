package com.aulara.payment.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.payment.domain.entity.Charge;
import com.aulara.payment.domain.entity.Payment;
import com.aulara.payment.domain.entity.PaymentAllocation;
import com.aulara.payment.dto.response.AllocationResponse;
import com.aulara.payment.mapper.ChargeMapper;
import com.aulara.payment.repository.ChargeRepository;
import com.aulara.payment.repository.PaymentAllocationRepository;
import com.aulara.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Applies payment money to charges (Phase 19) — the join that makes "who owes what" answerable. Two
 * conservation invariants hold at every step and are the reason money can be trusted here:
 *
 * <ul>
 *   <li><b>Never over-cover a charge</b>: the sum applied to a charge never exceeds its payable.</li>
 *   <li><b>Never over-draw a payment</b>: the sum drawn from a payment never exceeds its amount; the
 *       unapplied remainder is credit-on-account.</li>
 * </ul>
 *
 * <p>The charge guard runs under an {@code OPTIMISTIC_FORCE_INCREMENT} load, so two allocations racing
 * on one charge collide (the loser gets a 409). The payment guard runs under a pessimistic row lock, so
 * two allocations from one payment serialize instead of both passing a stale availability check.
 */
@Service
public class AllocationService {

    private static final Logger log = LoggerFactory.getLogger(AllocationService.class);

    private final ChargeRepository charges;
    private final PaymentAllocationRepository allocations;
    private final PaymentRepository payments;
    private final TenantResolver tenant;

    public AllocationService(ChargeRepository charges, PaymentAllocationRepository allocations,
                             PaymentRepository payments, TenantResolver tenant) {
        this.charges = charges;
        this.allocations = allocations;
        this.payments = payments;
        this.tenant = tenant;
    }

    /**
     * Auto-allocate a freshly recorded payment across the student's live charges, oldest due first, and
     * return the rows created. Runs inside the payment-record transaction (joins it). Any remainder that
     * outlives the open charges stays unapplied as credit-on-account — visible on the balance, and
     * applicable later via the manual override.
     */
    @Transactional
    public List<PaymentAllocation> autoAllocate(Payment payment, Long byUserId) {
        List<Charge> open = charges.findByOrganizationIdAndStudentIdAndVoidedFalseOrderByDueDateAscIdAsc(
                payment.getOrganizationId(), payment.getStudentId());
        BigDecimal remaining = payment.getAmount();
        List<PaymentAllocation> created = new ArrayList<>();
        for (Charge charge : open) {
            if (remaining.signum() <= 0) {
                break;
            }
            BigDecimal room = charge.payable().subtract(coveredOf(charge));
            if (room.signum() <= 0) {
                continue; // already fully covered — skip to the next oldest
            }
            BigDecimal applied = room.min(remaining);
            created.add(applyToCharge(payment.getOrganizationId(), payment.getId(), charge.getId(), applied, byUserId));
            remaining = remaining.subtract(applied);
        }
        log.info("auto-allocated payment {} (org {}, student {}): {} rows, {} left as credit",
                payment.getId(), payment.getOrganizationId(), payment.getStudentId(), created.size(), remaining);
        return created;
    }

    /**
     * Manual override: apply {@code amount} of an existing payment to a specific charge. Both the
     * payment and the charge must belong to the same student — a payment can only settle its own
     * student's obligations.
     */
    @Transactional
    public AllocationResponse allocateManually(Long chargeId, Long paymentId, BigDecimal amount, Long byUserId) {
        long orgId = tenant.orgId();
        Charge charge = charges.findByIdAndOrganizationId(chargeId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Charge", chargeId));
        Payment payment = payments.findByIdAndOrganizationIdForUpdate(paymentId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        if (!payment.getStudentId().equals(charge.getStudentId())) {
            throw new BadRequestException("Payment " + paymentId + " is for student " + payment.getStudentId()
                    + ", which does not match charge " + chargeId + "'s student " + charge.getStudentId());
        }
        BigDecimal available = payment.getAmount().subtract(allocations.allocatedForPayment(orgId, paymentId));
        if (amount.compareTo(available) > 0) {
            throw new BadRequestException("Allocation of " + amount + " exceeds the " + available
                    + " unallocated on payment " + paymentId);
        }
        return ChargeMapper.toAllocation(applyToCharge(orgId, paymentId, chargeId, amount, byUserId));
    }

    /**
     * The single guarded primitive both paths funnel through: load the charge forcing a version bump
     * (so concurrent allocations collide), refuse to over-cover it, then append the allocation row.
     */
    private PaymentAllocation applyToCharge(long orgId, Long paymentId, Long chargeId, BigDecimal amount,
                                            Long byUserId) {
        Charge charge = charges.findByIdAndOrganizationIdForUpdate(chargeId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Charge", chargeId));
        if (charge.isVoided()) {
            throw new ConflictException("Charge " + chargeId + " is void; it cannot receive money");
        }
        BigDecimal room = charge.payable().subtract(coveredOf(charge));
        if (amount.compareTo(room) > 0) {
            throw new BadRequestException("Allocation of " + amount + " exceeds the " + room
                    + " remaining on charge " + chargeId);
        }
        charges.save(charge); // persist the forced version increment alongside the new row
        return allocations.save(PaymentAllocation.apply(orgId, paymentId, chargeId, amount, byUserId));
    }

    private BigDecimal coveredOf(Charge charge) {
        return allocations.coveredForCharge(charge.getOrganizationId(), charge.getId());
    }
}
