package com.aulara.payment.repository;

import com.aulara.payment.domain.entity.Receipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ReceiptRepository extends JpaRepository<Receipt, Long> {

    Optional<Receipt> findByIdAndOrganizationId(Long id, Long organizationId);

    /** One receipt per payment — the idempotency check that makes issuance safe to retry. */
    Optional<Receipt> findByOrganizationIdAndPaymentId(Long organizationId, Long paymentId);
}
