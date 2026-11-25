package com.aulara.payment.repository;

import com.aulara.payment.domain.entity.Charge;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChargeRepository extends JpaRepository<Charge, Long>, JpaSpecificationExecutor<Charge> {

    Optional<Charge> findByIdAndOrganizationId(Long id, Long organizationId);

    /**
     * Loads a charge and <b>forces a version bump on commit</b> even though allocating money to it
     * changes no charge field (Phase 19). This is what makes two concurrent allocations to the same
     * charge collide: both force-increment, so the second to flush loses with an optimistic-lock 409
     * rather than silently double-covering the charge.
     */
    @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
    @Query("select c from Charge c where c.id = :id and c.organizationId = :orgId")
    Optional<Charge> findByIdAndOrganizationIdForUpdate(@Param("id") Long id, @Param("orgId") Long orgId);

    /** Phase A domain guard: at most one non-void charge per subscription (with ux_charge_subscription). */
    boolean existsByOrganizationIdAndSubscriptionIdAndVoidedFalse(Long organizationId, Long subscriptionId);

    /** A student's full charge history (including voided), oldest due first — the admin balance view. */
    List<Charge> findByOrganizationIdAndStudentIdOrderByDueDateAscIdAsc(Long organizationId, Long studentId);

    /** A student's live charges, oldest due first — the set auto-allocation walks. */
    List<Charge> findByOrganizationIdAndStudentIdAndVoidedFalseOrderByDueDateAscIdAsc(
            Long organizationId, Long studentId);

    /**
     * Payable owed per student across the org (gross − discount, live charges only). Paired with
     * {@code PaymentAllocationRepository.coveredByStudent} to build the debtors feed without loading
     * every row; Phase 20 layers aggregates and aging on top.
     */
    @Query("select c.studentId, sum(c.amount - c.discountAmount) from Charge c "
            + "where c.organizationId = :orgId and c.voided = false group by c.studentId")
    List<Object[]> payableByStudent(@Param("orgId") Long organizationId);

    /**
     * Per live charge: {@code (student_id, branch_id, due_date, payable, covered)} — the raw material
     * for the finance summary (aging + by-branch) and the debtors feed, computed in one scan. Native so
     * the covered sum can join allocations with a LEFT JOIN + GROUP BY (O(n log n), not correlated
     * subqueries). Phase 30 layers proper aggregate/aging indexes on top for large orgs.
     */
    @Query(value = "SELECT c.student_id, c.branch_id, c.due_date, (c.amount - c.discount_amount) AS payable, "
            + "COALESCE(SUM(a.amount), 0) AS covered "
            + "FROM charges c LEFT JOIN payment_allocations a ON a.charge_id = c.id "
            + "WHERE c.organization_id = :orgId AND NOT c.voided "
            + "GROUP BY c.id, c.student_id, c.branch_id, c.due_date, c.amount, c.discount_amount",
            nativeQuery = true)
    List<Object[]> liveChargeLines(@Param("orgId") Long organizationId);
}
