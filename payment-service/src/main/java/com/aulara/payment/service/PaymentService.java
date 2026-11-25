package com.aulara.payment.service;

import com.aulara.common.event.PaymentRecordedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.idempotency.ClientOperationStore;
import com.aulara.payment.client.DomainGateway;
import com.aulara.payment.client.dto.SubscriptionDto;
import com.aulara.payment.domain.entity.Payment;
import com.aulara.payment.dto.request.RecordPaymentRequest;
import com.aulara.payment.dto.response.PageResponse;
import com.aulara.payment.dto.response.PaymentResponse;
import com.aulara.payment.dto.response.PaymentSummaryResponse;
import com.aulara.payment.mapper.PaymentMapper;
import com.aulara.payment.messaging.PaymentEventPublisher;
import com.aulara.payment.repository.PaymentRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

@Service
public class PaymentService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final String RECORD_ENDPOINT = "POST /api/payments";

    private final PaymentRepository payments;
    private final DomainGateway domain;
    private final PaymentEventPublisher publisher;
    private final TenantResolver tenant;
    private final OrgTime orgTime;
    private final ClientOperationStore clientOps;
    private final AllocationService allocation;
    private final ReceiptService receipts;

    public PaymentService(PaymentRepository payments, DomainGateway domain, PaymentEventPublisher publisher,
                          TenantResolver tenant, OrgTime orgTime, ClientOperationStore clientOps,
                          AllocationService allocation, ReceiptService receipts) {
        this.payments = payments;
        this.domain = domain;
        this.publisher = publisher;
        this.tenant = tenant;
        this.orgTime = orgTime;
        this.clientOps = clientOps;
        this.allocation = allocation;
        this.receipts = receipts;
    }

    /**
     * Record an office payment (blueprint §10): the subscription and the student must both exist,
     * and the subscription must belong to that student. The recording admin is kept for audit.
     */
    @Transactional
    public PaymentResponse record(RecordPaymentRequest request, Long recordedByUserId, String idempotencyKey) {
        long orgId = tenant.orgId();
        if (CurrentUserContext.outOfBranchScope(request.branchId())) { // Phase E: only your branch (as for charges)
            throw new ForbiddenException("Cannot record a payment outside your branch");
        }
        // Write idempotency (Phase 13): a replayed Idempotency-Key returns the first payment's outcome
        // instead of recording a second one. Check-then-claim (never claim-then-read): on Postgres a
        // unique-violation INSERT aborts the whole transaction, so the common replay must resolve via
        // a plain SELECT and only a first-timer attempts the claim. The claim shares this transaction,
        // so a rolled-back recording releases the key. Absent key = legacy always-execute behavior.
        if (hasKey(idempotencyKey)) {
            var prior = clientOps.resultOf(orgId, idempotencyKey);
            if (prior.isPresent()) {
                return get(Long.valueOf(prior.get()));
            }
            if (!clientOps.claim(orgId, idempotencyKey, RECORD_ENDPOINT)) {
                throw new ConflictException(
                        "A payment for this Idempotency-Key is still being recorded; retry shortly.");
            }
        }

        SubscriptionDto subscription = domain.requireSubscription(request.subscriptionId());
        domain.requireStudent(request.studentId());
        if (!subscription.studentId().equals(request.studentId())) {
            throw new BadRequestException("Subscription " + request.subscriptionId()
                    + " belongs to student " + subscription.studentId() + ", not " + request.studentId());
        }
        LocalDate paidAt = request.paidAt() != null ? request.paidAt() : orgTime.today(orgId);
        if (paidAt.isAfter(orgTime.today(orgId))) {
            throw new BadRequestException("paidAt cannot be in the future"); // WriteRejectionCode.OCCURRED_AT_INVALID
        }
        Payment payment = payments.save(new Payment(orgId, request.subscriptionId(), request.studentId(),
                request.amount(), request.method(), paidAt, recordedByUserId, request.branchId()));

        // Receivables (Phase 19): apply the money to the student's open charges oldest-due-first, in
        // this same transaction. Any remainder stays as visible credit-on-account. A student with no
        // charges yet (the pre-receivables flow) simply records the payment with nothing to allocate.
        allocation.autoAllocate(payment, recordedByUserId);

        // Receipts (Phase 20): issue the gap-averse numbered receipt in the same transaction, so a
        // recorded payment always has its receipt and the numbering counter commits atomically with it.
        receipts.issueFor(payment);

        publisher.publishRecorded(new PaymentRecordedEvent(payment.getId(), payment.getSubscriptionId(),
                payment.getStudentId(), payment.getAmount(), payment.getMethod().name(), payment.getPaidAt(),
                domain.recipientsOf(payment.getStudentId())));
        if (hasKey(idempotencyKey)) {
            clientOps.saveResult(orgId, idempotencyKey, String.valueOf(payment.getId()));
        }
        return PaymentMapper.toResponse(payment);
    }

    private static boolean hasKey(String idempotencyKey) {
        return idempotencyKey != null && !idempotencyKey.isBlank();
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(Long id) {
        return payments.findByIdAndOrganizationId(id, tenant.orgId()).map(PaymentMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", id));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> list(Long studentId, LocalDate from, LocalDate to, int page, int size,
                                              java.time.LocalDateTime updatedAfter) {
        long orgId = tenant.orgId();
        Specification<Payment> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), orgId));
            if (studentId != null) {
                predicates.add(cb.equal(root.get("studentId"), studentId));
            }
            // Delta read (Phase 16): only rows changed since the client's checkpoint. Org and
            // row-level scoping above still apply — a delta read is never a bulk export.
            if (updatedAfter != null) {
                predicates.add(cb.greaterThan(root.get("updatedAt"), updatedAfter));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("paidAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("paidAt"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        // A delta read is ordered oldest-change-first so a client can walk pages and advance its
        // checkpoint safely; the normal listing keeps its newest-payment-first order.
        Sort sort = updatedAfter != null
                ? Sort.by("updatedAt").ascending().and(Sort.by("id").ascending())
                : Sort.by("paidAt").descending().and(Sort.by("id").descending());
        var pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), sort);
        return PageResponse.from(payments.findAll(spec, pageable), PaymentMapper::toResponse);
    }

    /** Summary strip: total collected + count for a month (default: the current month). */
    @Transactional(readOnly = true)
    public PaymentSummaryResponse summary(YearMonth month) {
        long orgId = tenant.orgId();
        YearMonth target = month != null ? month : YearMonth.now();
        LocalDate from = target.atDay(1);
        LocalDate to = target.atEndOfMonth();
        return new PaymentSummaryResponse(target.toString(),
                payments.totalBetween(orgId, from, to), payments.countByOrganizationIdAndPaidAtBetween(orgId, from, to));
    }
}
