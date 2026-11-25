package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.Invoice;
import com.aulara.organization.domain.enums.InvoiceStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    List<Invoice> findByOrganizationIdOrderByIdDesc(Long organizationId);

    List<Invoice> findByOrganizationIdAndStatus(Long organizationId, InvoiceStatus status);

    /** Renewal idempotency (Phase G): is there already an invoice for this exact term? */
    boolean existsByOrganizationIdAndPeriodStartAndPeriodEnd(Long organizationId,
                                                             LocalDate periodStart, LocalDate periodEnd);
}
