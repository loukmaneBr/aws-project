package com.aulara.subscription.messaging;

import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.event.EventEnvelope;
import com.aulara.common.event.UnentitledAttendanceEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import com.aulara.subscription.domain.entity.ProcessedAttendance;
import com.aulara.subscription.domain.entity.Subscription;
import com.aulara.subscription.domain.entity.UnentitledAttendance;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.domain.enums.SubscriptionType;
import com.aulara.subscription.repository.ProcessedAttendanceRepository;
import com.aulara.subscription.repository.SubscriptionRepository;
import com.aulara.subscription.repository.UnentitledAttendanceRepository;
import com.aulara.subscription.service.SubscriptionLifecycle;
import com.aulara.common.messaging.EventChannels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Deducts a session on PRESENT attendance (blueprint §9.3; PRESENT-only per plan v2 decision 2).
 * Idempotent under RabbitMQ's at-least-once delivery by two independent locks (Phase 11):
 * <ul>
 *   <li>the shared consumer inbox skips an exact message redelivery (same {@code eventId});</li>
 *   <li>the {@code processed_attendance} domain guard ensures the same (session, student) never
 *       deducts twice, even when re-emitted as a distinct event.</li>
 * </ul>
 * Both run inside the one listener transaction, so a rollback undoes both marks together.
 */
@Component
public class AttendanceEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(AttendanceEventConsumer.class);
    private static final String CONSUMER = "subscription-service.attendance";

    private final ProcessedAttendanceRepository processed;
    private final SubscriptionRepository subscriptions;
    private final SubscriptionLifecycle lifecycle;
    private final ProcessedEventStore inbox;
    private final SubscriptionEventPublisher publisher;
    private final UnentitledAttendanceRepository unentitled;
    private final TenantFallbackPolicy tenantFallback;

    public AttendanceEventConsumer(ProcessedAttendanceRepository processed,
                                   SubscriptionRepository subscriptions,
                                   SubscriptionLifecycle lifecycle,
                                   ProcessedEventStore inbox,
                                   SubscriptionEventPublisher publisher,
                                   UnentitledAttendanceRepository unentitled,
                                   TenantFallbackPolicy tenantFallback) {
        this.processed = processed;
        this.subscriptions = subscriptions;
        this.lifecycle = lifecycle;
        this.inbox = inbox;
        this.publisher = publisher;
        this.unentitled = unentitled;
        this.tenantFallback = tenantFallback;
    }

    @RabbitListener(queues = EventChannels.Q_ATTENDANCE_MARKED)
    @Transactional
    public void handle(AttendanceMarkedEvent event) {
        log.info("consuming attendance.marked -> {}", event);
        // M1: org from the event envelope; a missing org fails closed in prod (TenantFallbackPolicy), and
        // resolves to the default org only under an explicit dev/test profile.
        long orgId = tenantFallback.resolve(event.organizationId());
        // M2: scope this consumer's reads/writes to the event's org so RLS (the second isolation lock)
        // also applies on this money/entitlement async path — not only the explicit organizationId
        // predicates below. Set before the first DB access so the GUC is applied when the (JPA-delayed)
        // connection is borrowed; cleared in finally so a pooled connection never carries this scope on.
        TenantContext.set(orgId);
        try {
            // Message-identity inbox first. Legacy events without an eventId fall through to the domain
            // guard below (the tolerant window until every producer emits the envelope).
            if (event.eventId() != null && !inbox.markProcessed(CONSUMER, event.eventId(), orgId)) {
                log.info("duplicate delivery (eventId {}) — skipped by inbox", event.eventId());
                return;
            }
            if (processed.existsBySessionIdAndStudentId(event.sessionId(), event.studentId())) {
                log.info("duplicate delivery for session {} / student {} — skipped",
                        event.sessionId(), event.studentId());
                return;
            }
            ProcessedAttendance marker = processed.save(
                    new ProcessedAttendance(orgId, event.sessionId(), event.studentId()));

            if (!"PRESENT".equalsIgnoreCase(event.status())) {
                return; // ABSENT / LATE are recorded but never consume plan capacity
            }
            Subscription subscription = resolvePlan(orgId, event.studentId(), event.courseId());
            if (subscription == null) {
                flagUnentitled(orgId, event, "NO_PLAN"); // Phase C: attended without a plan — never silent
                return;
            }
            lifecycle.refresh(subscription);
            if (subscription.getStatus() == SubscriptionStatus.EXPIRED) {
                flagUnentitled(orgId, event, "EXPIRED"); // Phase C: attended on an expired plan — never silent
                return;
            }
            if (subscription.getType() == SubscriptionType.PACK) {
                // L9: never deduct past what the pack holds. An exhausted PACK is already EXPIRED and caught
                // above, so this is defense-in-depth — if a future change let an exhausted-but-not-EXPIRED
                // plan through, treat the mark as attended-on-an-expired-plan rather than over-consuming.
                if (!subscription.hasRoomToConsume()) {
                    log.warn("PACK {} has no room to consume (session {}, student {}) — flagging EXPIRED",
                            subscription.getId(), event.sessionId(), event.studentId());
                    flagUnentitled(orgId, event, "EXPIRED");
                    return;
                }
                subscription.consumeOneSession();
                // Remember which pack paid for this session, so a later correction refunds the right one
                // even if the student renews in the meantime (Phase 15).
                marker.deductedFrom(subscription.getId());
                lifecycle.refresh(subscription); // fires expiring-soon / expired transitions exactly once
            }
            // MONTHLY (Phase D): time-based — the active window covers the session; nothing to decrement.
        } finally {
            TenantContext.clear();
        }
    }

    /**
     * Phase C: a PRESENT mark the plan can't cover — publish {@code attendance.unentitled} so
     * notification-service flags the admins (and, if enabled, payment-service raises an ad-hoc charge).
     * Uses the event's org explicitly (the consumer runs outside a request/tenant context); the
     * (session, student) processed-guard above makes this fire exactly once.
     */
    private void flagUnentitled(long orgId, AttendanceMarkedEvent event, String reason) {
        log.warn("unentitled PRESENT: student {} course {} session {} ({}) — flagging admins",
                event.studentId(), event.courseId(), event.sessionId(), reason);
        publisher.publishUnentitledAttendance(new UnentitledAttendanceEvent(
                EventEnvelope.newEventId(), EventEnvelope.now(), orgId, EventEnvelope.currentCorrelationId(),
                EventEnvelope.CURRENT_VERSION, event.sessionId(), event.courseId(), event.studentId(), reason));
        // Persist the admin "à traiter" read-model too (Phase C). The (session, student) processed-guard
        // upstream makes this fire once; the unique constraint is the belt-and-suspenders backstop.
        if (!unentitled.existsBySessionIdAndStudentId(event.sessionId(), event.studentId())) {
            unentitled.save(new UnentitledAttendance(orgId, event.sessionId(), event.courseId(),
                    event.studentId(), reason));
        }
    }

    /**
     * The plan a PRESENT mark draws from (Phase B): the student's plan <b>for the session's course</b>.
     * L6: among that course's plans prefer one that can actually cover the mark — not EXPIRED (derived
     * via {@code displayStatus}, no write) and, for a PACK, with room — over merely the most recently
     * created, falling back to the latest created so the EXPIRED path still flags unentitled. Falls back
     * to a legacy course-agnostic plan during the transition, and — for a legacy event with no course —
     * to the plain latest-by-student. So a mid-migration org never breaks, while a fully-migrated one
     * never drains another course's pack. (Exclusivity means there is normally one live plan per course,
     * so the preference is defensive against anomalous/legacy multi-plan data.)
     */
    private Subscription resolvePlan(long orgId, Long studentId, Long courseId) {
        if (courseId == null) {
            return subscriptions
                    .findFirstByOrganizationIdAndStudentIdOrderByCreatedAtDescIdDesc(orgId, studentId)
                    .orElse(null);
        }
        List<Subscription> forCourse = subscriptions.findByOrganizationIdAndCourseIdAndStudentIdIn(
                orgId, courseId, List.of(studentId));
        if (!forCourse.isEmpty()) {
            return preferUsable(forCourse);
        }
        return subscriptions
                .findFirstByOrganizationIdAndStudentIdAndCourseIdIsNullOrderByCreatedAtDescIdDesc(orgId, studentId)
                .orElse(null);
    }

    /** L6: newest plan that can cover the mark (not derived-EXPIRED, and a PACK must have room); else the newest. */
    private Subscription preferUsable(List<Subscription> plans) {
        return plans.stream()
                .sorted(java.util.Comparator.comparing(Subscription::getCreatedAt).reversed())
                .filter(p -> lifecycle.displayStatus(p) != SubscriptionStatus.EXPIRED
                        && (p.getType() != SubscriptionType.PACK || p.hasRoomToConsume()))
                .findFirst()
                .orElseGet(() -> plans.stream()
                        .max(java.util.Comparator.comparing(Subscription::getCreatedAt)).orElseThrow());
    }
}
