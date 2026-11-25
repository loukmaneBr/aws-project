package com.aulara.payment.repository;

import com.aulara.payment.domain.entity.PaymentAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, Long> {

    /** All rows for a charge, positive and reversal alike — what a void iterates to compensate. */
    List<PaymentAllocation> findByOrganizationIdAndChargeId(Long organizationId, Long chargeId);

    /** All rows for a payment — the raw material for a receipt's allocation snapshot. */
    List<PaymentAllocation> findByOrganizationIdAndPaymentId(Long organizationId, Long paymentId);

    /** Net money currently applied to a charge (signed sum; reversals pull it back down). */
    @Query("select coalesce(sum(a.amount), 0) from PaymentAllocation a "
            + "where a.organizationId = :orgId and a.chargeId = :chargeId")
    BigDecimal coveredForCharge(@Param("orgId") Long organizationId, @Param("chargeId") Long chargeId);

    /** Net money currently drawn from a payment; its amount minus this is credit-on-account. */
    @Query("select coalesce(sum(a.amount), 0) from PaymentAllocation a "
            + "where a.organizationId = :orgId and a.paymentId = :paymentId")
    BigDecimal allocatedForPayment(@Param("orgId") Long organizationId, @Param("paymentId") Long paymentId);

    /** Net covered per charge for a batch of charges — the per-row inputs to a balance view. */
    @Query("select a.chargeId, coalesce(sum(a.amount), 0) from PaymentAllocation a "
            + "where a.organizationId = :orgId and a.chargeId in :chargeIds group by a.chargeId")
    List<Object[]> coveredByChargeIds(@Param("orgId") Long organizationId,
                                      @Param("chargeIds") Collection<Long> chargeIds);

    /**
     * Net money drawn from a student's non-legacy payments. Subtracted from {@code nonLegacyPaidByStudent}
     * it yields credit-on-account: payment money that isn't (yet) applied to any charge.
     */
    @Query(value = "SELECT COALESCE(SUM(a.amount), 0) FROM payment_allocations a "
            + "JOIN payments p ON a.payment_id = p.id "
            + "WHERE p.organization_id = :orgId AND p.student_id = :studentId AND p.legacy = false",
            nativeQuery = true)
    BigDecimal allocatedFromStudentPayments(@Param("orgId") Long organizationId,
                                            @Param("studentId") Long studentId);

    /** Net covered per student across live charges — the debtors-feed counterpart to payableByStudent. */
    @Query(value = "SELECT c.student_id, COALESCE(SUM(a.amount), 0) "
            + "FROM payment_allocations a JOIN charges c ON a.charge_id = c.id "
            + "WHERE c.organization_id = :orgId AND c.voided = false GROUP BY c.student_id",
            nativeQuery = true)
    List<Object[]> coveredByStudent(@Param("orgId") Long organizationId);
}
