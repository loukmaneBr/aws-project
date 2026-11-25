package com.aulara.payment.service;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.event.ChargeCreatedEvent;
import com.aulara.common.event.SubscriptionCreatedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.payment.client.DomainGateway;
import com.aulara.payment.domain.entity.Charge;
import com.aulara.payment.domain.entity.InstallmentPlan;
import com.aulara.payment.domain.entity.PaymentAllocation;
import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.domain.enums.ChargeType;
import com.aulara.payment.dto.request.CreateChargeRequest;
import com.aulara.payment.dto.request.CreateInstallmentPlanRequest;
import com.aulara.payment.dto.response.ChargeResponse;
import com.aulara.payment.dto.response.PageResponse;
import com.aulara.payment.mapper.ChargeMapper;
import com.aulara.payment.messaging.ChargeEventPublisher;
import com.aulara.payment.repository.ChargeRepository;
import com.aulara.payment.repository.ChargeSpecifications;
import com.aulara.payment.repository.InstallmentPlanRepository;
import com.aulara.payment.repository.PaymentAllocationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Issues and voids receivables (Phase 19): single charges with issue-time discounts, installment plans
 * that generate N charges summing exactly to the total, and voids done as compensating entries that
 * never delete history. Every issuance emits {@code charge.created} on the outbox so the family is told.
 */
@Service
public class ChargeService {

    private static final Logger log = LoggerFactory.getLogger(ChargeService.class);
    private static final int MAX_PAGE_SIZE = 100;

    private final ChargeRepository charges;
    private final InstallmentPlanRepository plans;
    private final PaymentAllocationRepository allocations;
    private final DomainGateway domain;
    private final ChargeEventPublisher publisher;
    private final TenantResolver tenant;
    private final OrgTime orgTime;
    private final AuditRecorder audit;
    private final String defaultCurrency;

    public ChargeService(ChargeRepository charges, InstallmentPlanRepository plans,
                         PaymentAllocationRepository allocations, DomainGateway domain,
                         ChargeEventPublisher publisher, TenantResolver tenant, OrgTime orgTime, AuditRecorder audit,
                         @Value("${aulara.receivables.currency:DZD}") String defaultCurrency) {
        this.charges = charges;
        this.plans = plans;
        this.allocations = allocations;
        this.domain = domain;
        this.publisher = publisher;
        this.tenant = tenant;
        this.orgTime = orgTime;
        this.audit = audit;
        this.defaultCurrency = defaultCurrency;
    }

    /** Issue one charge. The discount is applied at issue-time; its reason stays internal. */
    @Transactional
    public ChargeResponse createCharge(CreateChargeRequest request, Long byUserId) {
        long orgId = tenant.orgId();
        if (CurrentUserContext.outOfBranchScope(request.branchId())) { // Phase E: only your branch
            throw new ForbiddenException("Cannot issue a charge outside your branch");
        }
        domain.requireStudent(request.studentId());
        BigDecimal discount = request.discountAmount() != null ? request.discountAmount() : BigDecimal.ZERO;
        if (discount.compareTo(request.amount()) > 0) {
            throw new BadRequestException("Discount " + discount + " cannot exceed the amount " + request.amount());
        }
        String currency = currencyOf(request.currency());
        Charge charge = charges.save(new Charge(orgId, request.studentId(), request.type(), request.amount(),
                discount, request.discountReason(), currency, request.dueDate(), null, null, byUserId,
                request.branchId(), null));
        emitCreated(charge, null, null);
        log.info("charge issued: org={} student={} type={} payable={} due={} (charge {})",
                orgId, request.studentId(), request.type(), charge.payable(), request.dueDate(), charge.getId());
        return ChargeMapper.toResponse(charge, BigDecimal.ZERO, orgTime.today(orgId));
    }

    /**
     * Create an installment plan and generate its charges in one transaction. The split guarantees
     * <b>Σ(charges) == total</b> exactly: each installment is the total floored to the cent, and the
     * last one absorbs the remainder.
     */
    @Transactional
    public List<ChargeResponse> createInstallmentPlan(CreateInstallmentPlanRequest request, Long byUserId) {
        long orgId = tenant.orgId();
        domain.requireStudent(request.studentId());
        String currency = currencyOf(request.currency());
        int n = request.installmentCount();

        InstallmentPlan plan = plans.save(new InstallmentPlan(orgId, request.studentId(), request.type(),
                request.totalAmount(), n, request.firstDueDate(), request.cadence(), byUserId));

        BigDecimal each = request.totalAmount().divide(BigDecimal.valueOf(n), 2, RoundingMode.FLOOR);
        BigDecimal allButLast = each.multiply(BigDecimal.valueOf(n - 1L));
        BigDecimal last = request.totalAmount().subtract(allButLast); // absorbs the rounding remainder

        List<ChargeResponse> issued = new ArrayList<>(n);
        List<Long> recipients = domain.recipientsOf(request.studentId()); // resolve once, reuse per charge
        for (int k = 0; k < n; k++) {
            BigDecimal amount = (k < n - 1) ? each : last;
            LocalDate due = request.cadence().advance(request.firstDueDate(), k);
            int number = k + 1;
            Charge charge = charges.save(new Charge(orgId, request.studentId(), request.type(), amount,
                    BigDecimal.ZERO, null, currency, due, plan.getId(), number, byUserId, request.branchId(), null));
            publisher.publishCreated(new ChargeCreatedEvent(charge.getId(), request.studentId(),
                    request.type().name(), charge.payable(), currency, due, number, n, recipients));
            issued.add(ChargeMapper.toResponse(charge, BigDecimal.ZERO, orgTime.today(orgId)));
        }
        log.info("installment plan {} created: org={} student={} total={} in {} charges",
                plan.getId(), orgId, request.studentId(), request.totalAmount(), n);
        return issued;
    }

    /**
     * Phase A — issue the receivable for a lesson plan the family just bought or renewed. Driven by
     * {@code subscription.created}, so entitlement and money are one truth (never a priced plan that bills
     * nothing). Idempotent by two locks: the consumer inbox (message identity, in the listener) plus this
     * domain guard — at most one non-void charge per subscription, also enforced by ux_charge_subscription.
     * Runs under the consumer's org (from the event), not a request tenant.
     */
    @Transactional
    public void createFromSubscription(SubscriptionCreatedEvent event) {
        // M1: the org comes from the tenant context the consumer set from the event (M2), resolved
        // fail-closed by TenantResolver (prod) rather than the old silent org-1 fallback.
        long orgId = tenant.orgId();
        if (charges.existsByOrganizationIdAndSubscriptionIdAndVoidedFalse(orgId, event.subscriptionId())) {
            log.info("charge already exists for subscription {} — skipped", event.subscriptionId());
            return;
        }
        Long actor = event.createdByUserId() != null ? event.createdByUserId() : 0L;
        Charge charge = charges.save(new Charge(orgId, event.studentId(), ChargeType.PACK, event.amount(),
                BigDecimal.ZERO, null, defaultCurrency, event.dueDate(), null, null, actor, null,
                event.subscriptionId()));
        publisher.publishCreated(new ChargeCreatedEvent(charge.getId(), event.studentId(),
                ChargeType.PACK.name(), charge.payable(), defaultCurrency, event.dueDate(),
                null, null, recipientsFor(event.studentId())));
        log.info("charge issued from subscription {}: org={} student={} payable={} (charge {})",
                event.subscriptionId(), orgId, event.studentId(), charge.payable(), charge.getId());
    }

    /**
     * Phase C (optional, off by default) — raise an ad-hoc drop-in charge for a session a student attended
     * with no active plan, at a configured flat rate. Runs under the consumer's org (from the event), not a
     * request tenant. Idempotency is the consumer inbox: a student is marked at most once per session, so
     * there is one unentitled event per (session, student).
     */
    @Transactional
    public void createDropIn(long orgId, Long studentId, BigDecimal amount, LocalDate dueDate) {
        Charge charge = charges.save(new Charge(orgId, studentId, ChargeType.TUITION, amount,
                BigDecimal.ZERO, null, defaultCurrency, dueDate, null, null, 0L, null, null));
        publisher.publishCreated(new ChargeCreatedEvent(charge.getId(), studentId,
                ChargeType.TUITION.name(), charge.payable(), defaultCurrency, dueDate, null, null,
                recipientsFor(studentId)));
        log.info("drop-in charge issued: org={} student={} amount={} (charge {})",
                orgId, studentId, amount, charge.getId());
    }

    private List<Long> recipientsFor(Long studentId) {
        try {
            return domain.recipientsOf(studentId);
        } catch (RuntimeException ex) {
            log.warn("could not resolve recipients for student {}: {}", studentId, ex.toString());
            return List.of(studentId);
        }
    }

    /**
     * Void a charge as a compensating entry (ORG_ADMIN, controller-gated). The charge keeps its history;
     * each still-effective allocation gets a reversal row that returns that money to the paying payment
     * as credit-on-account. Nothing is ever deleted.
     */
    @Transactional
    public ChargeResponse voidCharge(Long chargeId, String reason, Long byUserId) {
        long orgId = tenant.orgId();
        Charge charge = charges.findByIdAndOrganizationIdForUpdate(chargeId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Charge", chargeId));
        if (charge.isVoided()) {
            throw new ConflictException("Charge " + chargeId + " is already void");
        }
        List<PaymentAllocation> rows = allocations.findByOrganizationIdAndChargeId(orgId, chargeId);
        Set<Long> alreadyReversed = new HashSet<>();
        for (PaymentAllocation row : rows) {
            if (row.getReversesAllocationId() != null) {
                alreadyReversed.add(row.getReversesAllocationId());
            }
        }
        for (PaymentAllocation row : rows) {
            if (row.getAmount().signum() > 0 && !alreadyReversed.contains(row.getId())) {
                allocations.save(PaymentAllocation.reversalOf(row, byUserId));
            }
        }
        charge.voidCharge(reason, byUserId, LocalDateTime.now());
        charges.save(charge);
        audit.record("charge.voided", "Charge", chargeId,
                "voided charge " + chargeId + " (" + charge.getAmount() + " " + charge.getCurrency() + ")", reason);
        log.info("charge voided: org={} charge={} by user {} — {}", orgId, chargeId, byUserId, reason);
        return ChargeMapper.toResponse(charge, allocations.coveredForCharge(orgId, chargeId), orgTime.today(orgId));
    }

    @Transactional(readOnly = true)
    public ChargeResponse getCharge(Long chargeId) {
        long orgId = tenant.orgId();
        Charge charge = charges.findByIdAndOrganizationId(chargeId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Charge", chargeId));
        if (CurrentUserContext.outOfBranchScope(charge.getBranchId())) { // Phase E: reads as not-found
            throw new ResourceNotFoundException("Charge", chargeId);
        }
        return ChargeMapper.toResponse(charge, allocations.coveredForCharge(orgId, chargeId), orgTime.today(orgId));
    }

    /**
     * List charges with optional filters. Org, student, and Phase E branch confinement are pushed into
     * SQL ({@link ChargeSpecifications}). Status and overdue are <b>derived</b> (computed from coverage
     * and due date), so they cannot be a SQL predicate.
     *
     * <p>M7: with no derived filter the database pages the full matching set and reports accurate
     * {@code totalElements}/{@code totalPages}; only the page's charges have coverage resolved. With a
     * status/overdue filter the branch-scoped set is materialized (no arbitrary scan cap — the pre-M7
     * org path capped at 1000, so charges past the cap were invisible and the totals were wrong), each
     * status computed, then the filter and paging applied in memory with totals over the filtered set.
     */
    @Transactional(readOnly = true)
    public PageResponse<ChargeResponse> listCharges(Long studentId, ChargeStatus status, Boolean overdue,
                                                    int page, int size) {
        long orgId = tenant.orgId();
        Collection<Long> branchIds = CurrentUserContext.branchScope().orElse(null);
        Specification<Charge> spec = ChargeSpecifications.forListing(orgId, studentId, branchIds);
        Sort sort = Sort.by("dueDate").ascending().and(Sort.by("id").ascending());
        int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int pageNumber = Math.max(page, 0);
        LocalDate today = orgTime.today(orgId);

        if (status == null && !Boolean.TRUE.equals(overdue)) {
            // No derived predicate: a real DB page, so totals are exact and only the page is scored.
            Page<Charge> result = charges.findAll(spec, PageRequest.of(pageNumber, pageSize, sort));
            Map<Long, BigDecimal> covered = coveredByCharge(orgId, result.getContent());
            List<ChargeResponse> content = result.getContent().stream()
                    .map(c -> ChargeMapper.toResponse(c, covered.getOrDefault(c.getId(), BigDecimal.ZERO), today))
                    .toList();
            return new PageResponse<>(content, pageNumber, pageSize, result.getTotalElements(), result.getTotalPages());
        }

        List<Charge> candidates = charges.findAll(spec, sort);
        Map<Long, BigDecimal> coveredByCharge = coveredByCharge(orgId, candidates);
        List<ChargeResponse> all = new ArrayList<>(candidates.size());
        for (Charge c : candidates) {
            ChargeResponse response = ChargeMapper.toResponse(c,
                    coveredByCharge.getOrDefault(c.getId(), BigDecimal.ZERO), today);
            if (status != null && response.status() != status) {
                continue;
            }
            if (Boolean.TRUE.equals(overdue) && response.status() != ChargeStatus.OVERDUE) {
                continue;
            }
            all.add(response);
        }

        int from = Math.min(pageNumber * pageSize, all.size());
        int to = Math.min(from + pageSize, all.size());
        int totalPages = (int) Math.ceil((double) all.size() / pageSize);
        return new PageResponse<>(all.subList(from, to), pageNumber, pageSize, all.size(), totalPages);
    }

    private Map<Long, BigDecimal> coveredByCharge(long orgId, List<Charge> candidates) {
        if (candidates.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = candidates.stream().map(Charge::getId).toList();
        Map<Long, BigDecimal> map = new HashMap<>();
        for (Object[] row : allocations.coveredByChargeIds(orgId, ids)) {
            map.put(((Number) row[0]).longValue(),
                    row[1] instanceof BigDecimal bd ? bd : new BigDecimal(Objects.toString(row[1], "0")));
        }
        return map;
    }

    private void emitCreated(Charge charge, Integer installmentNumber, Integer installmentCount) {
        // L8: resolve recipients through the fallback-wrapped recipientsFor (as the subscription/drop-in
        // paths do), so a transient user-service blip cannot throw here and roll back a committed charge
        // issuance; notification-service falls back to the student id if the list is just the student.
        publisher.publishCreated(new ChargeCreatedEvent(charge.getId(), charge.getStudentId(),
                charge.getType().name(), charge.payable(), charge.getCurrency(), charge.getDueDate(),
                installmentNumber, installmentCount, recipientsFor(charge.getStudentId())));
    }

    /**
     * M13: a charge is always issued in the organization's single configured currency. The request's
     * {@code currency} is optional and defaults to it; a value that differs is <b>rejected</b> rather than
     * silently creating mixed-currency state the rest of the domain cannot handle — balances sum across a
     * student's charges and report one currency, and auto-allocation applies a payment to the oldest charge
     * regardless of denomination. (Supporting genuinely multiple currencies would be a separate feature.)
     */
    private String currencyOf(String requested) {
        if (requested == null || requested.isBlank() || requested.equalsIgnoreCase(defaultCurrency)) {
            return defaultCurrency;
        }
        throw new BadRequestException("Charges must be issued in the organization's currency ("
                + defaultCurrency + "); multiple currencies are not supported (got " + requested + ")");
    }
}
