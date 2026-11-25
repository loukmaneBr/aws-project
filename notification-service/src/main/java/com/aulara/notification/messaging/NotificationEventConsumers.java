package com.aulara.notification.messaging;

import com.aulara.common.event.AttendanceCorrectedEvent;
import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.event.ChangeRequestDecidedEvent;
import com.aulara.common.event.ChargeCreatedEvent;
import com.aulara.common.event.PaymentRecordedEvent;
import com.aulara.common.event.RenewalDecidedEvent;
import com.aulara.common.event.RenewalRequestedEvent;
import com.aulara.common.event.SaasBillingReminderEvent;
import com.aulara.common.event.SessionCancelledEvent;
import com.aulara.common.event.SessionCreatedEvent;
import com.aulara.common.event.SessionRescheduledEvent;
import com.aulara.common.event.SubscriptionExpiredEvent;
import com.aulara.common.event.SubscriptionExpiringSoonEvent;
import com.aulara.common.event.TeacherSubstitutedEvent;
import com.aulara.common.event.UnentitledAttendanceEvent;
import com.aulara.common.event.DomainEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import com.aulara.notification.client.AudienceResolver;
import com.aulara.notification.domain.enums.NotificationType;
import com.aulara.notification.domain.enums.RelatedEntityType;
import com.aulara.notification.inbox.MongoProcessedEventStore;
import com.aulara.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The full trigger table (plan v2 §1.1 / spec §6): every consumed event becomes one persisted
 * notification per affected recipient. Recipient lists are producer-embedded; the ADMIN audit
 * audience is resolved here (leniently — a user-service outage never blocks primary recipients).
 */
@Component
public class NotificationEventConsumers {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventConsumers.class);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm");
    private static final String CONSUMER = "notification-service.events";

    private final NotificationService notifications;
    private final AudienceResolver audience;
    private final MongoProcessedEventStore inbox;
    private final TenantFallbackPolicy tenantFallback;

    public NotificationEventConsumers(NotificationService notifications, AudienceResolver audience,
                                      MongoProcessedEventStore inbox, TenantFallbackPolicy tenantFallback) {
        this.notifications = notifications;
        this.audience = audience;
        this.inbox = inbox;
        this.tenantFallback = tenantFallback;
    }

    @RabbitListener(queues = EventChannels.Q_ATTENDANCE_MARKED_NOTIFICATION)
    public void onAttendanceMarked(AttendanceMarkedEvent event) {
        log.info("consuming attendance.marked -> {}", event);
        if (!"ABSENT".equalsIgnoreCase(event.status())) {
            return; // only absences alert the family (spec §6)
        }
        consume(event, () ->
                notifications.notifyAll(event.recipientIds(), NotificationType.ALERT,
                        "Absence recorded",
                        "The student was marked absent for today's session.",
                        RelatedEntityType.SESSION, event.sessionId()));
    }

    /**
     * A corrected mark tells the family the record changed (Phase 15). The correction's internal
     * {@code reason} is deliberately absent from the event and so cannot leak into a guardian-facing
     * message — the audit detail belongs to the admin view only.
     */
    @RabbitListener(queues = EventChannels.Q_ATTENDANCE_CORRECTED_NOTIFICATION)
    public void onAttendanceCorrected(AttendanceCorrectedEvent event) {
        log.info("consuming attendance.corrected -> {}", event);
        consume(event, () ->
                notifications.notifyAll(event.recipientIds(), NotificationType.INFO,
                        "Attendance updated",
                        "The attendance record for a recent session was updated to "
                                + friendly(event.newStatus()) + ".",
                        RelatedEntityType.SESSION, event.sessionId()));
    }

    private static String friendly(String status) {
        return status == null ? "updated" : status.toLowerCase();
    }

    @RabbitListener(queues = EventChannels.Q_SESSION_CREATED)
    public void onSessionCreated(SessionCreatedEvent event) {
        log.info("consuming session.created -> {}", event);
        consume(event, () ->
                notifications.notifyAll(List.of(event.teacherId()), NotificationType.INFO,
                        "New session assigned",
                        "New session: " + event.courseName() + ", " + event.startTime().format(WHEN) + ".",
                        RelatedEntityType.SESSION, event.sessionId()));
    }

    @RabbitListener(queues = EventChannels.Q_SESSION_CANCELLED)
    public void onSessionCancelled(SessionCancelledEvent event) {
        log.info("consuming session.cancelled -> {}", event);
        consume(event, () ->
                notifications.notifyAll(event.recipientIds(), NotificationType.INFO,
                        "Session cancelled",
                        "Session cancelled: " + event.courseName() + " on " + event.startTime().format(WHEN) + ".",
                        RelatedEntityType.SESSION, event.sessionId()));
    }

    @RabbitListener(queues = EventChannels.Q_SESSION_RESCHEDULED)
    public void onSessionRescheduled(SessionRescheduledEvent event) {
        log.info("consuming session.rescheduled -> {}", event);
        consume(event, () ->
                notifications.notifyAll(event.recipientIds(), NotificationType.INFO,
                        "Session rescheduled",
                        event.courseName() + " moved from " + event.oldStartTime().format(WHEN)
                                + " to " + event.newStartTime().format(WHEN) + ".",
                        RelatedEntityType.SESSION, event.newSessionId()));
    }

    /**
     * A substitute teacher stepped in for one session (Phase 23). The roster's students/guardians and
     * both teachers are told; the event carries the fan-out, so no audience resolution happens here.
     */
    @RabbitListener(queues = EventChannels.Q_TEACHER_SUBSTITUTED_NOTIFICATION)
    public void onTeacherSubstituted(TeacherSubstitutedEvent event) {
        log.info("consuming teacher.substituted -> {}", event);
        consume(event, () ->
                notifications.notifyAll(event.recipientIds(), NotificationType.INFO,
                        "Teacher change",
                        "The teacher for " + friendlyCourse(event.courseName()) + " on "
                                + event.startTime().format(WHEN) + " has changed.",
                        RelatedEntityType.SESSION, event.sessionId()));
    }

    private static String friendlyCourse(String courseName) {
        return courseName != null ? courseName : "a session";
    }

    @RabbitListener(queues = EventChannels.Q_CHANGE_REQUEST_DECIDED)
    public void onChangeRequestDecided(ChangeRequestDecidedEvent event) {
        log.info("consuming change.request.decided -> {}", event);
        boolean approved = "APPROVED".equalsIgnoreCase(event.decision());
        consume(event, () ->
                notifications.notifyAll(List.of(event.requestedByTeacherId()),
                        approved ? NotificationType.INFO : NotificationType.WARNING,
                        "Change request " + event.decision().toLowerCase(),
                        "Your " + event.type().toLowerCase() + " request for " + event.courseName()
                                + " was " + (approved ? "approved." : "not approved."),
                        RelatedEntityType.CHANGE_REQUEST, event.changeRequestId()));
    }

    @RabbitListener(queues = EventChannels.Q_SUBSCRIPTION_EXPIRING_SOON)
    public void onSubscriptionExpiringSoon(SubscriptionExpiringSoonEvent event) {
        log.info("consuming subscription.expiring.soon -> {}", event);
        consume(event, () ->
                notifications.notifyAll(withAdmins(event.recipientIds()), NotificationType.WARNING,
                        "Subscription expiring soon",
                        "The plan ends on " + event.endDate() + " (" + event.sessionsLeft() + " sessions left).",
                        RelatedEntityType.SUBSCRIPTION, event.subscriptionId()));
    }

    @RabbitListener(queues = EventChannels.Q_SUBSCRIPTION_EXPIRED)
    public void onSubscriptionExpired(SubscriptionExpiredEvent event) {
        log.info("consuming subscription.expired -> {}", event);
        consume(event, () ->
                notifications.notifyAll(withAdmins(event.recipientIds()), NotificationType.WARNING,
                        "Subscription expired",
                        "The plan has expired. Renew to keep attending sessions.",
                        RelatedEntityType.SUBSCRIPTION, event.subscriptionId()));
    }

    @RabbitListener(queues = EventChannels.Q_SUBSCRIPTION_RENEWAL_REQUESTED)
    public void onRenewalRequested(RenewalRequestedEvent event) {
        log.info("consuming subscription.renewal.requested -> {}", event);
        consume(event, () ->
                notifications.notifyAll(audience.adminIdsOrEmpty(), NotificationType.INFO,
                        "Renewal requested",
                        "A renewal was requested for subscription " + event.subscriptionId() + ". Review it in the queue.",
                        RelatedEntityType.SUBSCRIPTION, event.subscriptionId()));
    }

    @RabbitListener(queues = EventChannels.Q_SUBSCRIPTION_RENEWAL_DECIDED)
    public void onRenewalDecided(RenewalDecidedEvent event) {
        log.info("consuming subscription.renewal.decided -> {}", event);
        boolean approved = "APPROVED".equalsIgnoreCase(event.decision());
        consume(event, () ->
                notifications.notifyAll(List.of(event.requestedByUserId()),
                        approved ? NotificationType.INFO : NotificationType.WARNING,
                        "Renewal " + event.decision().toLowerCase(),
                        approved ? "Your renewal was confirmed — the new plan is active."
                                : "Your renewal request was not approved. Contact the center for details.",
                        RelatedEntityType.SUBSCRIPTION,
                        approved ? event.newSubscriptionId() : event.subscriptionId()));
    }

    @RabbitListener(queues = EventChannels.Q_PAYMENT_RECORDED)
    public void onPaymentRecorded(PaymentRecordedEvent event) {
        log.info("consuming payment.recorded -> {}", event);
        consume(event, () ->
                notifications.notifyAll(withAdmins(event.recipientIds()), NotificationType.INFO,
                        "Payment recorded",
                        event.amount() + " received (" + event.method() + ") on " + event.paidAt() + ".",
                        RelatedEntityType.PAYMENT, event.paymentId()));
    }

    /**
     * A new charge tells the paying family what is owed and when (Phase 19). The event carries only the
     * payable amount — the discount's internal reason is never on the wire, so it cannot leak into this
     * guardian-facing message. Reuses the same {@code notifyAll} path as every other notice, so it is
     * preference-respecting to the same degree.
     */
    @RabbitListener(queues = EventChannels.Q_CHARGE_CREATED_NOTIFICATION)
    public void onChargeCreated(ChargeCreatedEvent event) {
        log.info("consuming charge.created -> {}", event);
        consume(event, () ->
                notifications.notifyAll(event.recipientIds(), NotificationType.INFO,
                        "New charge",
                        chargeMessage(event),
                        RelatedEntityType.CHARGE, event.chargeId()));
    }

    /**
     * A PRESENT mark the plan couldn't cover (Phase C, D2): the center's admins are flagged so an
     * attended-but-unbilled session is never silent. Admin audience resolved here; the family is not told.
     */
    @RabbitListener(queues = EventChannels.Q_UNENTITLED_ATTENDANCE_NOTIFICATION)
    public void onUnentitledAttendance(UnentitledAttendanceEvent event) {
        log.info("consuming attendance.unentitled -> {}", event);
        consume(event, () ->
                notifications.notifyAll(audience.adminIdsOrEmpty(), NotificationType.WARNING,
                        "Attendance without an active plan",
                        "EXPIRED".equalsIgnoreCase(event.reason())
                                ? "A student attended on an expired plan — review and renew or bill."
                                : "A student attended without an active plan for the course — review and bill.",
                        RelatedEntityType.SESSION, event.sessionId()));
    }

    /**
     * A tenant's own Aulara billing reminder (Phase H): the trial-ending countdown or the locked notice,
     * sent to the centre's admins/owner. This is what the centre owes Aulara — never a family's plan.
     */
    @RabbitListener(queues = EventChannels.Q_SAAS_BILLING_REMINDER_NOTIFICATION)
    public void onSaasBillingReminder(SaasBillingReminderEvent event) {
        log.info("consuming saas.billing.reminder -> {}", event);
        boolean locked = "LOCKED".equalsIgnoreCase(event.kind());
        consume(event, () ->
                notifications.notifyAll(audience.adminIdsOrEmpty(),
                        locked ? NotificationType.ALERT : NotificationType.WARNING,
                        locked ? "Subscription locked" : "Trial ending soon",
                        locked
                                ? "Your Aulara subscription is locked. The owner can still sign in to settle the outstanding invoice — access is restored the moment it is paid."
                                : "Your free trial ends on " + event.referenceDate() + " — "
                                        + event.daysRemaining() + " day(s) left. Choose a plan to keep access.",
                        RelatedEntityType.ORGANIZATION, event.organizationId()));
    }

    private static String chargeMessage(ChargeCreatedEvent event) {
        String body = friendlyType(event.chargeType()) + " of " + event.amount() + " " + event.currency()
                + " is due on " + event.dueDate();
        if (event.installmentNumber() != null && event.installmentCount() != null) {
            body += " (installment " + event.installmentNumber() + " of " + event.installmentCount() + ")";
        }
        return body + ".";
    }

    private static String friendlyType(String type) {
        if (type == null || type.isEmpty()) {
            return "Charge";
        }
        return type.charAt(0) + type.substring(1).toLowerCase();
    }

    private List<Long> withAdmins(List<Long> primary) {
        List<Long> recipients = new ArrayList<>(primary == null ? List.of() : primary);
        recipients.addAll(audience.adminIdsOrEmpty());
        return recipients;
    }

    /**
     * Runs one handler within its event's tenant and message-identity guards:
     * <ul>
     *   <li>the tenant context is set from the envelope, so the notification is tagged with — and the
     *       admin audience resolved within — the event's own organization (legacy envelopes fall back
     *       to the single-center default #1);</li>
     *   <li>the inbox skips an exact redelivery (same {@code eventId}) so a duplicate never double-posts
     *       a bell; a legacy event without an eventId is processed without dedupe during the tolerant
     *       window.</li>
     * </ul>
     *
     * <p>M5: the fan-out runs <b>before</b> the inbox marker is recorded (not claim-first). A thrown
     * handler therefore leaves the event unmarked, so RabbitMQ retry/DLQ can redeliver and re-process it
     * instead of the marker being committed up-front and the failed notification being silently dropped.
     * The pre-delivery {@code isProcessed} read suppresses redeliveries of an already-handled event; the
     * narrow concurrent-redelivery window can post a duplicate bell (decided by the marker's unique
     * {@code _id}), which is acceptable at bell grade — a lost notification was not.
     *
     * <p>Package-private so the ordering (marker only after success) can be unit-tested directly.
     */
    void consume(DomainEvent event, Runnable action) {
        Long organizationId = event.organizationId();
        TenantContext.set(tenantFallback.resolve(organizationId));
        try {
            UUID eventId = event.eventId();
            if (eventId != null && inbox.isProcessed(CONSUMER, eventId)) {
                log.info("duplicate delivery (eventId {}) — skipped by inbox", eventId);
                return;
            }
            action.run(); // fan-out first; a throw propagates (unmarked) so retry/DLQ can re-process
            if (eventId != null) {
                inbox.markProcessed(CONSUMER, eventId, organizationId); // record only on success
            }
        } finally {
            TenantContext.clear();
        }
    }
}
