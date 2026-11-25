package com.aulara.payment.repository;

import com.aulara.payment.domain.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long>, JpaSpecificationExecutor<Payment> {

    Optional<Payment> findByIdAndOrganizationId(Long id, Long organizationId);

    /**
     * Loads a payment with a row-level write lock (Phase 19): a manual allocation holds the payment
     * while it checks and grows the payment's drawn total, so two concurrent allocations from the same
     * payment cannot both pass the "never over-draw a payment" guard and over-commit its money.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id and p.organizationId = :orgId")
    Optional<Payment> findByIdAndOrganizationIdForUpdate(@Param("id") Long id, @Param("orgId") Long orgId);

    @Query("select coalesce(sum(p.amount), 0) from Payment p "
            + "where p.organizationId = :orgId and p.paidAt between :from and :to")
    BigDecimal totalBetween(@Param("orgId") Long organizationId,
                            @Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * Total money a student has paid through the receivables flow (legacy ledger rows excluded — the
     * documented policy). Minus what has been drawn from those payments, this is credit-on-account.
     */
    @Query("select coalesce(sum(p.amount), 0) from Payment p "
            + "where p.organizationId = :orgId and p.studentId = :studentId and p.legacy = false")
    BigDecimal nonLegacyPaidByStudent(@Param("orgId") Long organizationId, @Param("studentId") Long studentId);

    long countByOrganizationIdAndPaidAtBetween(Long organizationId, LocalDate from, LocalDate to);

    /** Collected in a period grouped by the recorded-at branch (null branch = unassigned). */
    @Query("select p.branchId, coalesce(sum(p.amount), 0) from Payment p "
            + "where p.organizationId = :orgId and p.paidAt between :from and :to group by p.branchId")
    List<Object[]> collectedByBranch(@Param("orgId") Long organizationId,
                                     @Param("from") LocalDate from, @Param("to") LocalDate to);
}
