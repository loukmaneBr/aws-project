package com.aulara.subscription.messaging;

import com.aulara.common.event.AttendanceCorrectedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import com.aulara.common.messaging.EventChannels;
import com.aulara.subscription.domain.entity.ProcessedAttendance;
import com.aulara.subscription.domain.entity.Subscription;
import com.aulara.subscription.repository.ProcessedAttendanceRepository;
import com.aulara.subscription.repository.SubscriptionRepository;
import com.aulara.subscription.service.SubscriptionLifecycle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies the pack delta of an attendance correction (Phase 15) — the money-carrying half of the
 * feature.
 *
 * <p><b>The delta rule is derived, not enumerated.</b> Only PRESENT consumes a session (plan v2
 * decision 2), so the delta of any correction is simply
 * {@code consumes(newStatus) - consumes(oldStatus)}: +1 deducts one more, -1 refunds one, 0 leaves the
 * balance alone. Expressing it this way means the whole status matrix is covered by construction and
 * cannot drift as statuses are added.
 *
 * <p><b>Idempotency.</b> The correction id <em>is</em> the event id, so the shared inbox makes a
 * replay — whether from broker redelivery or a client retry — a no-op. This matters more here than
 * anywhere else in the system: a double-applied refund is money quietly created.
 *
 * <p><b>Anomalies park.</b> A refund with nothing consumed, or a deduction on a full pack, means the
 * world disagrees with our books. Those throw, so the message retries and then lands in the DLQ for a
 * human — silently clamping would hide a real accounting problem.
 */
@Component
public class AttendanceCorrectionConsumer {

    private static final Logger log = LoggerFactory.getLogger(AttendanceCorrectionConsumer.class);
    private static final String CONSUMER = "subscription-service.attendance-corrected";

    private final ProcessedEventStore inbox;
    private final ProcessedAttendanceRepository processed;
    private final SubscriptionRepository subscriptions;
    private final SubscriptionLifecycle lifecycle;
    private final TenantFallbackPolicy tenantFallback;

    public AttendanceCorrectionConsumer(ProcessedEventStore inbox, ProcessedAttendanceRepository processed,
                                        SubscriptionRepository subscriptions, SubscriptionLifecycle lifecycle,
                                        TenantFallbackPolicy tenantFallback) {
        this.inbox = inbox;
        this.processed = processed;
        this.subscriptions = subscriptions;
        this.lifecycle = lifecycle;
        this.tenantFallback = tenantFallback;
    }

    /** Only a PRESENT mark consumes a session from the pack. */
    private static boolean consumesASession(String status) {
        return "PRESENT".equalsIgnoreCase(status);
    }

    /** The pack delta between two statuses: +1 deduct, -1 refund, 0 no change. */
    static int deltaOf(String oldStatus, String newStatus) {
        return (consumesASession(newStatus) ? 1 : 0) - (consumesASession(oldStatus) ? 1 : 0);
    }

    @RabbitListener(queues = EventChannels.Q_ATTENDANCE_CORRECTED)
    @Transactional
    public void handle(AttendanceCorrectedEvent event) {
        log.info("consuming attendance.corrected -> {}", event);
        long orgId = tenantFallback.resolve(event.organizationId());
        // M2: scope this pack-adjusting consumer to the event's org so RLS (the second isolation lock)
        // also applies on this money path. Set before the first DB touch; cleared in finally.
        TenantContext.set(orgId);
        try {
            apply(event, orgId);
        } finally {
            TenantContext.clear();
        }
    }

    private void apply(AttendanceCorrectedEvent event, long orgId) {
        if (event.eventId() != null && !inbox.markProcessed(CONSUMER, event.eventId(), orgId)) {
            log.info("duplicate correction {} — skipped by inbox", event.eventId());
            return;
        }

        int delta = deltaOf(event.oldStatus(), event.newStatus());
        if (delta == 0) {
            log.info("correction {} -> {} does not change pack usage for student {}",
                    event.oldStatus(), event.newStatus(), event.studentId());
            return;
        }

        ProcessedAttendance marker = processed
                .findByOrganizationIdAndSessionIdAndStudentId(orgId, event.sessionId(), event.studentId())
                .orElse(null);
        Subscription subscription = resolveSubscription(orgId, event, marker);
        if (subscription == null) {
            // Nothing to adjust and nothing we can do about it here; the correction itself stands.
            log.error("no subscription found for student {} — correction {} not applied to any pack",
                    event.studentId(), event.eventId());
            return;
        }

        if (delta > 0) {
            if (!subscription.hasRoomToConsume()) {
                throw new IllegalStateException("correction " + event.eventId() + " would deduct beyond the "
                        + "capacity of subscription " + subscription.getId() + " (student " + event.studentId()
                        + "): parking for review");
            }
            subscription.consumeOneSession();
        } else if (!subscription.releaseOneSession()) {
            throw new IllegalStateException("correction " + event.eventId() + " would refund a session to "
                    + "subscription " + subscription.getId() + " (student " + event.studentId()
                    + ") which has none consumed: parking for review");
        }

        // L5: record which pack this correction touched so a LATER re-correction of the same (session,
        // student) refunds/deducts the SAME pack rather than re-resolving to the student's latest plan
        // (which may have changed via a renewal in between). A deduct sets the pack; a refund clears it,
        // since the session is no longer held by any pack.
        if (marker != null) {
            marker.deductedFrom(delta > 0 ? subscription.getId() : null);
        }

        log.info("correction {} applied: student {} {} -> {} (delta {}) on subscription {}",
                event.eventId(), event.studentId(), event.oldStatus(), event.newStatus(),
                delta, subscription.getId());
        lifecycle.refresh(subscription);
    }

    /**
     * The pack to adjust: the one the original attendance was deducted from when we recorded it (the
     * {@code marker}'s {@code deductedFrom}), otherwise the student's latest plan (rows written before
     * Phase 15, and corrections of marks that never consumed anything).
     */
    private Subscription resolveSubscription(long orgId, AttendanceCorrectedEvent event, ProcessedAttendance marker) {
        Long deductedFrom = marker != null ? marker.getSubscriptionId() : null;
        if (deductedFrom != null) {
            return subscriptions.findByIdAndOrganizationId(deductedFrom, orgId).orElse(null);
        }
        return subscriptions
                .findFirstByOrganizationIdAndStudentIdOrderByCreatedAtDescIdDesc(orgId, event.studentId())
                .orElse(null);
    }
}
