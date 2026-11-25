package com.aulara.payment.service;

import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.payment.domain.entity.Payment;
import com.aulara.payment.domain.entity.PaymentAllocation;
import com.aulara.payment.domain.entity.Receipt;
import com.aulara.payment.domain.entity.ReceiptCounter;
import com.aulara.payment.dto.response.ReceiptResponse;
import com.aulara.payment.dto.response.ReceiptSnapshot;
import com.aulara.payment.repository.ChargeRepository;
import com.aulara.payment.repository.PaymentAllocationRepository;
import com.aulara.payment.repository.PaymentRepository;
import com.aulara.payment.repository.ReceiptCounterRepository;
import com.aulara.payment.repository.ReceiptRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Issues receipts as immutable facts (Phase 20). Numbering is gap-averse and dupe-free: the per-org
 * counter row is locked, read, and advanced within the issuing transaction — never a {@code MAX+1}
 * scan. Issuance is idempotent per payment (one receipt each), safe to call on payment-record and again
 * on demand; the snapshot is frozen once so reprints are identical forever.
 *
 * <p>A dedicated {@link ObjectMapper} keeps snapshot serialization independent of any app-wide Jackson
 * customization (the same rationale as the outbox mapper).
 */
@Service
public class ReceiptService {

    private static final Logger log = LoggerFactory.getLogger(ReceiptService.class);

    private final ReceiptRepository receipts;
    private final ReceiptCounterRepository counters;
    private final PaymentAllocationRepository allocations;
    private final ChargeRepository charges;
    private final PaymentRepository payments;
    private final TenantResolver tenant;
    private final OrgTime orgTime;
    private final String prefixBase;
    private final ObjectMapper mapper = new ObjectMapper();

    public ReceiptService(ReceiptRepository receipts, ReceiptCounterRepository counters,
                          PaymentAllocationRepository allocations, ChargeRepository charges,
                          PaymentRepository payments, TenantResolver tenant, OrgTime orgTime,
                          @Value("${aulara.receipts.prefix:RC}") String prefixBase) {
        this.receipts = receipts;
        this.counters = counters;
        this.allocations = allocations;
        this.charges = charges;
        this.payments = payments;
        this.tenant = tenant;
        this.orgTime = orgTime;
        this.prefixBase = prefixBase;
    }

    /**
     * Issue (or return the existing) receipt for a payment. Called inside the payment-record transaction
     * and again on demand. Check-lock-recheck: a fast lookup avoids the lock when the receipt already
     * exists; otherwise the counter lock serializes minting, and a re-check under the lock closes the
     * race where two issuances for the same payment run at once.
     */
    @Transactional
    public Receipt issueFor(Payment payment) {
        long orgId = payment.getOrganizationId();
        var fast = receipts.findByOrganizationIdAndPaymentId(orgId, payment.getId());
        if (fast.isPresent()) {
            return fast.get();
        }
        counters.ensureExists(orgId, prefixBase + orgId);
        ReceiptCounter counter = counters.findByOrgIdForUpdate(orgId)
                .orElseThrow(() -> new IllegalStateException("receipt counter missing for org " + orgId));
        var underLock = receipts.findByOrganizationIdAndPaymentId(orgId, payment.getId());
        if (underLock.isPresent()) {
            return underLock.get();
        }
        long seq = counter.takeNext();
        counters.save(counter);
        LocalDateTime issuedAt = LocalDateTime.now();
        // L10: the number's year segment is the ORG's calendar year, not the server's (issuedAt stays the
        // server-clock record timestamp). The sequence not resetting per year is a separate, deliberate
        // numbering choice (business rule) left untouched.
        int orgYear = orgTime.today(orgId).getYear();
        String number = "%s-%d-%06d".formatted(counter.getPrefix(), orgYear, seq);
        String snapshot = mapper.writeValueAsString(buildSnapshot(orgId, payment, number, issuedAt));
        Receipt receipt = receipts.save(new Receipt(orgId, payment.getId(), payment.getStudentId(), number,
                payment.getAmount(), payment.getBranchId(), issuedAt, snapshot));
        log.info("receipt issued: org={} payment={} number={}", orgId, payment.getId(), number);
        return receipt;
    }

    /** On-demand issuance for a payment (e.g. a legacy row that never got a receipt). Org-scoped. */
    @Transactional
    public ReceiptResponse issueForPayment(Long paymentId) {
        long orgId = tenant.orgId();
        Payment payment = payments.findByIdAndOrganizationId(paymentId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        return toResponse(issueFor(payment));
    }

    @Transactional(readOnly = true)
    public Receipt requireReceipt(Long id) {
        return receipts.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Receipt", id));
    }

    /** Parses the stored snapshot back to inline JSON so the client renders exactly what was issued. */
    public ReceiptResponse toResponse(Receipt r) {
        return new ReceiptResponse(r.getId(), r.getNumber(), r.getPaymentId(), r.getStudentId(),
                r.getAmount(), r.getBranchId(), r.getIssuedAt(), mapper.readTree(r.getSnapshot()));
    }

    private ReceiptSnapshot buildSnapshot(long orgId, Payment payment, String number, LocalDateTime issuedAt) {
        Map<Long, BigDecimal> netByCharge = new LinkedHashMap<>();
        for (PaymentAllocation a : allocations.findByOrganizationIdAndPaymentId(orgId, payment.getId())) {
            netByCharge.merge(a.getChargeId(), a.getAmount(), BigDecimal::add);
        }
        List<ReceiptSnapshot.AllocationLine> lines = new ArrayList<>();
        BigDecimal allocatedTotal = BigDecimal.ZERO;
        for (Map.Entry<Long, BigDecimal> e : netByCharge.entrySet()) {
            if (e.getValue().signum() == 0) {
                continue; // a charge whose allocation was fully reversed contributes nothing to the receipt
            }
            String type = charges.findByIdAndOrganizationId(e.getKey(), orgId)
                    .map(c -> c.getType().name()).orElse(null);
            lines.add(new ReceiptSnapshot.AllocationLine(e.getKey(), type, e.getValue()));
            allocatedTotal = allocatedTotal.add(e.getValue());
        }
        return new ReceiptSnapshot(number, issuedAt, orgId, payment.getBranchId(),
                new ReceiptSnapshot.PaymentLine(payment.getId(), payment.getStudentId(), payment.getAmount(),
                        payment.getMethod().name(), payment.getPaidAt()),
                lines, allocatedTotal, payment.getAmount().subtract(allocatedTotal));
    }
}
