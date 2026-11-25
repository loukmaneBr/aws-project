package com.aulara.payment.repository;

import com.aulara.payment.domain.entity.ReceiptCounter;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ReceiptCounterRepository extends JpaRepository<ReceiptCounter, Long> {

    /**
     * Idempotently ensures the org's counter row exists before it is locked (Phase 20). Two concurrent
     * first-issuances serialize on the primary key here (one inserts, the other's DO NOTHING waits then
     * finds it), so the subsequent {@code FOR UPDATE} always has a row to lock — no race on row zero.
     */
    @Modifying
    @Query(value = "INSERT INTO receipt_counters (organization_id, prefix, next) VALUES (:orgId, :prefix, 1) "
            + "ON CONFLICT (organization_id) DO NOTHING", nativeQuery = true)
    void ensureExists(@Param("orgId") long orgId, @Param("prefix") String prefix);

    /**
     * Loads the org's counter with a pessimistic row lock (Phase 20). Issuance reads {@code next} and
     * advances it while holding this lock, so concurrent receipts for one org serialize and the
     * sequence is gap-averse and dupe-free — the lock, not a {@code MAX+1} scan, is the guarantee.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ReceiptCounter c where c.organizationId = :orgId")
    Optional<ReceiptCounter> findByOrgIdForUpdate(@Param("orgId") Long orgId);
}
