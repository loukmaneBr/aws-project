package com.aulara.subscription.service;

import com.aulara.common.event.RenewalDecidedEvent;
import com.aulara.common.event.RenewalRequestedEvent;
import com.aulara.common.event.SubscriptionCreatedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.subscription.client.UserGateway;
import com.aulara.subscription.domain.entity.RenewalRequest;
import com.aulara.subscription.domain.entity.Subscription;
import com.aulara.subscription.domain.enums.RenewalStatus;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.domain.enums.SubscriptionType;
import com.aulara.subscription.dto.request.ApprovePlanRequest;
import com.aulara.subscription.dto.request.CreateSubscriptionRequest;
import com.aulara.subscription.dto.response.EntitlementResponse;
import com.aulara.subscription.dto.response.PageResponse;
import com.aulara.subscription.dto.response.RenewalRequestResponse;
import com.aulara.subscription.dto.response.SubscriptionResponse;
import com.aulara.subscription.dto.response.SubscriptionStatsResponse;
import com.aulara.subscription.mapper.SubscriptionMapper;
import com.aulara.subscription.messaging.SubscriptionEventPublisher;
import com.aulara.subscription.repository.RenewalRequestRepository;
import com.aulara.subscription.repository.SubscriptionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SubscriptionService {

    private static final int MAX_PAGE_SIZE = 100;

    private final SubscriptionRepository subscriptions;
    private final RenewalRequestRepository renewals;
    private final SubscriptionLifecycle lifecycle;
    private final SubscriptionEventPublisher publisher;
    private final UserGateway users;
    private final TenantResolver tenant;
    private final CapabilityGuard capabilityGuard;
    private final OrgTime orgTime;

    public SubscriptionService(SubscriptionRepository subscriptions, RenewalRequestRepository renewals,
                               SubscriptionLifecycle lifecycle, SubscriptionEventPublisher publisher,
                               UserGateway users, TenantResolver tenant, CapabilityGuard capabilityGuard,
                               OrgTime orgTime) {
        this.subscriptions = subscriptions;
        this.renewals = renewals;
        this.lifecycle = lifecycle;
        this.publisher = publisher;
        this.users = users;
        this.tenant = tenant;
        this.capabilityGuard = capabilityGuard;
        this.orgTime = orgTime;
    }

    // ------------------------------------------------------------- creation

    @Transactional
    public SubscriptionResponse create(CreateSubscriptionRequest request) {
        if (!request.endDate().isAfter(request.startDate())) {
            throw new BadRequestException("endDate must be after startDate");
        }
        // Phase D: a PACK is session-based (needs a positive count); a MONTHLY plan is time-based (no count).
        Integer totalSessions = request.type() == SubscriptionType.PACK ? request.totalSessions() : null;
        if (request.type() == SubscriptionType.PACK && (totalSessions == null || totalSessions < 1)) {
            throw new BadRequestException("A PACK plan requires totalSessions >= 1");
        }
        users.requireStudent(request.studentId());
        long orgId = tenant.orgId();
        assertNoLivePlanForCourse(orgId, request.studentId(), request.courseId());
        Subscription subscription = subscriptions.save(new Subscription(orgId, request.studentId(), request.courseId(),
                request.type(), totalSessions, request.startDate(), request.endDate(), request.price()));
        lifecycle.refresh(subscription);
        // Phase A: issue the receivable for this plan (payment-service consumes subscription.created).
        publisher.publishCreated(new SubscriptionCreatedEvent(subscription.getId(), subscription.getStudentId(),
                subscription.getCourseId(), subscription.getPrice(), subscription.getStartDate(), actingUserId()));
        return SubscriptionMapper.toResponse(subscription);
    }

    /** Exclusivity (spec §5.1, Phase B): at most one ACTIVE or EXPIRING_SOON plan per (student, course). */
    private void assertNoLivePlanForCourse(long orgId, Long studentId, Long courseId) {
        List<Subscription> live = subscriptions.findByOrganizationIdAndStudentIdAndCourseIdAndStatusNot(
                orgId, studentId, courseId, SubscriptionStatus.EXPIRED);
        live.forEach(lifecycle::refresh);
        boolean stillLive = live.stream().anyMatch(s -> s.getStatus() != SubscriptionStatus.EXPIRED);
        if (stillLive) {
            throw new ConflictException("Student " + studentId
                    + " already has an active or expiring subscription for course " + courseId);
        }
    }

    // --------------------------------------------------------------- reads

    @Transactional(readOnly = true)
    public SubscriptionResponse get(Long id) {
        Subscription subscription = require(id);
        assertViewAllowed(subscription);
        // M8: derive the display status purely — no write, no transition event, no remote recipient call.
        return SubscriptionMapper.toResponse(subscription, lifecycle.displayStatus(subscription));
    }

    /** Latest plan of a student (the "current plan" — also session-service's activity check). */
    @Transactional(readOnly = true)
    public SubscriptionResponse currentOf(Long studentId) {
        Subscription subscription = subscriptions
                .findFirstByOrganizationIdAndStudentIdOrderByCreatedAtDescIdDesc(tenant.orgId(), studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription for student", studentId));
        assertViewAllowed(subscription);
        return SubscriptionMapper.toResponse(subscription, lifecycle.displayStatus(subscription));
    }

    @Transactional(readOnly = true)
    public PageResponse<SubscriptionResponse> list(SubscriptionStatus status, int page, int size,
                                                   java.time.LocalDateTime updatedAfter) {
        long orgId = tenant.orgId();
        // A delta read walks oldest-change-first; the normal listing stays newest-plan-first.
        var pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE),
                updatedAfter != null ? Sort.by("updatedAt").ascending() : Sort.by("createdAt").descending());
        var result = updatedAfter != null
                ? subscriptions.findByOrganizationIdAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(orgId, updatedAfter, pageable)
                : status == null
                ? subscriptions.findByOrganizationId(orgId, pageable)
                : subscriptions.findByOrganizationIdAndStatus(orgId, status, pageable);
        // M8: pure display derivation per row — a listing no longer writes or notifies.
        return PageResponse.from(result, s -> SubscriptionMapper.toResponse(s, lifecycle.displayStatus(s)));
    }

    @Transactional(readOnly = true)
    public SubscriptionStatsResponse stats() {
        long orgId = tenant.orgId();
        // M8: derive the dashboard counts from the display status in memory rather than refreshing (which
        // would write transitions and fan out notifications from a GET). The nightly sweep persists them.
        long active = 0;
        List<SubscriptionStatsResponse.ExpiringSoonEntry> expiring = new ArrayList<>();
        for (Subscription s : subscriptions.findByOrganizationIdAndStatusNot(orgId, SubscriptionStatus.EXPIRED)) {
            switch (lifecycle.displayStatus(s)) {
                case ACTIVE -> active++;
                case EXPIRING_SOON -> expiring.add(new SubscriptionStatsResponse.ExpiringSoonEntry(
                        s.getId(), s.getStudentId(), s.getEndDate(), s.sessionsLeft()));
                default -> { /* display-EXPIRED: not active, not expiring-soon */ }
            }
        }
        return new SubscriptionStatsResponse(active, expiring.size(), expiring);
    }

    /**
     * Phase C (D3): the plan status of each listed student on one course — the batch behind a roster's
     * entitlement badges. M8: derives each plan's display status purely (no write/notify), then folds each
     * student's plans to the strongest status: ACTIVE &gt; EXPIRING_SOON &gt; EXPIRED, else NONE when the
     * student holds no plan for the course. One query for the whole roster — no per-student fan-out.
     */
    @Transactional(readOnly = true)
    public List<EntitlementResponse> entitlements(Long courseId, List<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return List.of();
        }
        List<Subscription> rows = subscriptions.findByOrganizationIdAndCourseIdAndStudentIdIn(
                tenant.orgId(), courseId, studentIds);
        Map<Long, List<SubscriptionStatus>> byStudent = rows.stream()
                .collect(Collectors.groupingBy(Subscription::getStudentId,
                        Collectors.mapping(lifecycle::displayStatus, Collectors.toList())));
        return studentIds.stream().distinct()
                .map(sid -> new EntitlementResponse(sid, entitlementStatus(byStudent.get(sid))))
                .toList();
    }

    private static String entitlementStatus(List<SubscriptionStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return "NONE";
        }
        boolean expiring = false;
        boolean expired = false;
        for (SubscriptionStatus status : statuses) {
            switch (status) {
                case ACTIVE -> {
                    return SubscriptionStatus.ACTIVE.name();
                }
                case EXPIRING_SOON -> expiring = true;
                case EXPIRED -> expired = true;
            }
        }
        return expiring ? SubscriptionStatus.EXPIRING_SOON.name()
                : expired ? SubscriptionStatus.EXPIRED.name() : "NONE";
    }

    // ------------------------------------------------------------- renewal

    /** Admin path: renew immediately — new row, old plan retired silently (history preserved). */
    @Transactional
    public SubscriptionResponse renewNow(Long subscriptionId) {
        Subscription old = lifecycle.refresh(require(subscriptionId));
        LocalDate today = orgTime.today(old.getOrganizationId()); // org's own calendar day (H3)
        LocalDate newStart = old.getEndDate().isAfter(today) ? old.getEndDate() : today;
        long durationDays = Math.max(ChronoUnit.DAYS.between(old.getStartDate(), old.getEndDate()), 1);
        // L6: retire the plan being renewed first, then re-assert the one-live-plan-per-course rule before
        // creating its replacement — the create path enforces exclusivity but renewNow previously skipped
        // the re-check, so a second live plan that had slipped in would not be caught. With `old` now
        // EXPIRED it is excluded from the check; any OTHER live plan for the course trips a 409.
        if (old.getStatus() != SubscriptionStatus.EXPIRED) {
            lifecycle.retireSilently(old);
        }
        assertNoLivePlanForCourse(old.getOrganizationId(), old.getStudentId(), old.getCourseId());
        Subscription renewed = subscriptions.save(new Subscription(old.getOrganizationId(), old.getStudentId(),
                old.getCourseId(), old.getType(), old.getTotalSessions(), newStart, newStart.plusDays(durationDays),
                old.getPrice()));
        lifecycle.refresh(renewed);
        // Phase A: a renewal is a new plan — issue its charge too (fixes "Approuver & créer la charge").
        publisher.publishCreated(new SubscriptionCreatedEvent(renewed.getId(), renewed.getStudentId(),
                renewed.getCourseId(), renewed.getPrice(), renewed.getStartDate(), actingUserId()));
        return SubscriptionMapper.toResponse(renewed);
    }

    /** Parent/student path: an approval-gated request ("the center will confirm shortly"). */
    @Transactional
    public RenewalRequestResponse requestRenewal(Long subscriptionId, CurrentUser requester) {
        Subscription subscription = require(subscriptionId);
        boolean owns = switch (requester.role()) {
            case STUDENT -> requester.userId().equals(subscription.getStudentId());
            case PARENT -> users.recipientsOf(subscription.getStudentId()).contains(requester.userId());
            default -> false;
        };
        if (!owns) {
            throw new ForbiddenException("Only the student or their guardian may request a renewal");
        }
        if (renewals.existsBySubscriptionIdAndStatus(subscriptionId, RenewalStatus.PENDING)) {
            throw new ConflictException("A renewal request for subscription " + subscriptionId + " is already pending");
        }
        RenewalRequest request = renewals.save(
                new RenewalRequest(subscription.getOrganizationId(), subscriptionId, requester.userId()));
        publisher.publishRenewalRequested(new RenewalRequestedEvent(
                request.getId(), subscriptionId, subscription.getStudentId(), requester.userId()));
        return SubscriptionMapper.toResponse(request, subscription.getStudentId());
    }

    /**
     * Parent/student path for a course with no plan yet: an approval-gated FIRST-plan request. The
     * family only names the target; an admin sets the terms at approval (mirrors {@link #requestRenewal}).
     */
    @Transactional
    public RenewalRequestResponse requestFirstPlan(Long studentId, Long courseId, CurrentUser requester) {
        boolean owns = switch (requester.role()) {
            case STUDENT -> requester.userId().equals(studentId);
            case PARENT -> users.recipientsOf(studentId).contains(requester.userId());
            default -> false;
        };
        if (!owns) {
            throw new ForbiddenException("Only the student or their guardian may request a plan");
        }
        long orgId = tenant.orgId();
        users.requireStudent(studentId);
        // If a plan is already live, the family should renew it, not open a first-plan ask.
        assertNoLivePlanForCourse(orgId, studentId, courseId);
        if (renewals.existsByOrganizationIdAndCourseIdAndStudentIdAndStatus(
                orgId, courseId, studentId, RenewalStatus.PENDING)) {
            throw new ConflictException(
                    "A plan request for course " + courseId + " is already pending for student " + studentId);
        }
        RenewalRequest request = renewals.save(new RenewalRequest(orgId, studentId, courseId, requester.userId()));
        publisher.publishRenewalRequested(new RenewalRequestedEvent(
                request.getId(), null, studentId, requester.userId()));
        return SubscriptionMapper.toResponse(request, studentId);
    }

    /**
     * Admin approval. A RENEWAL clones the existing plan; a FIRST_PLAN needs {@code details} — the admin's
     * terms — from which a brand-new subscription is created (its {@code subscription.created} raises the
     * charge, exactly as an admin-created plan does). Either way the request is marked APPROVED.
     */
    @Transactional
    public SubscriptionResponse approveRenewal(Long requestId, Long adminUserId, ApprovePlanRequest details) {
        RenewalRequest request = requireRenewal(requestId);
        if (request.getStatus() != RenewalStatus.PENDING) {
            throw new ConflictException("Renewal request " + requestId + " was already decided");
        }
        SubscriptionResponse created;
        if (request.isFirstPlan()) {
            if (details == null) {
                throw new BadRequestException("Approving a first-plan request requires the plan details");
            }
            created = create(new CreateSubscriptionRequest(request.getStudentId(), request.getCourseId(),
                    details.type(), details.totalSessions(), details.startDate(), details.endDate(), details.price()));
        } else {
            created = renewNow(request.getSubscriptionId());
        }
        request.approve(adminUserId);
        publisher.publishRenewalDecided(new RenewalDecidedEvent(request.getId(), request.getSubscriptionId(),
                created.id(), created.studentId(), request.getRequestedByUserId(), RenewalStatus.APPROVED.name()));
        return created;
    }

    @Transactional
    public RenewalRequestResponse rejectRenewal(Long requestId, Long adminUserId) {
        RenewalRequest request = requireRenewal(requestId);
        if (request.getStatus() != RenewalStatus.PENDING) {
            throw new ConflictException("Renewal request " + requestId + " was already decided");
        }
        request.reject(adminUserId);
        Long studentId = studentIdOf(request);
        publisher.publishRenewalDecided(new RenewalDecidedEvent(request.getId(), request.getSubscriptionId(),
                null, studentId, request.getRequestedByUserId(), RenewalStatus.REJECTED.name()));
        return SubscriptionMapper.toResponse(request, studentId);
    }

    @Transactional(readOnly = true)
    public List<RenewalRequestResponse> listRenewalRequests(RenewalStatus status) {
        long orgId = tenant.orgId();
        List<RenewalRequest> list = status == null
                ? renewals.findByOrganizationIdOrderByCreatedAtDesc(orgId)
                : renewals.findByOrganizationIdAndStatusOrderByCreatedAtAsc(orgId, status);
        return list.stream()
                .map(r -> SubscriptionMapper.toResponse(r, studentIdOf(r)))
                .toList();
    }

    /** A renewal derives its student from the subscription; a first-plan carries it on the request itself. */
    private Long studentIdOf(RenewalRequest request) {
        return request.isFirstPlan()
                ? request.getStudentId()
                : require(request.getSubscriptionId()).getStudentId();
    }

    // ------------------------------------------------------------ internal

    private Subscription require(Long id) {
        return subscriptions.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Subscription", id));
    }

    private RenewalRequest requireRenewal(Long id) {
        return renewals.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("RenewalRequest", id));
    }

    /** The acting admin, for attributing the plan's charge; null outside a request context. */
    private Long actingUserId() {
        CurrentUser me = CurrentUserContext.get();
        return me != null ? me.userId() : null;
    }

    /**
     * Row-level scope (spec §5.11). No identity = trusted internal service call (same model as
     * the user-service lookups); with identity: admin, the student themselves, or a guardian.
     */
    private void assertViewAllowed(Subscription subscription) {
        CurrentUser me = CurrentUserContext.get();
        if (me == null || me.role().isAdminLevel()) {
            return;
        }
        // Phase K delegation: a desk operator holding a money/plan capability (a branch manager or front desk
        // with MANAGE_SUBSCRIPTIONS / RECORD_PAYMENT) may READ a student's plan — matching the write gate
        // already enforced on POST /api/subscriptions and /{id}/renew. `allows` is true only when the
        // capability flag is enabled (admins hold all implicitly, but they returned above), so with the flag
        // off this is a no-op and the family check below is unchanged. The read stays org-scoped: the plan was
        // loaded org-predicated, so this never reaches another tenant.
        if (capabilityGuard.allows(Capability.MANAGE_SUBSCRIPTIONS)
                || capabilityGuard.allows(Capability.RECORD_PAYMENT)) {
            return;
        }
        boolean allowed = switch (me.role()) {
            case STUDENT -> me.userId().equals(subscription.getStudentId());
            case PARENT -> users.recipientsOf(subscription.getStudentId()).contains(me.userId());
            default -> false;
        };
        if (!allowed) {
            throw new ForbiddenException("Not allowed to view subscription " + subscription.getId());
        }
    }
}
