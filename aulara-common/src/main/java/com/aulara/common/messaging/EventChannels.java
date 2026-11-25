package com.aulara.common.messaging;

/**
 * Single source of truth for the RabbitMQ topology (blueprint §12): one topic exchange, one durable
 * queue and routing key per event type. Producers and consumers reference these constants so they
 * can never disagree on names.
 */
public final class EventChannels {

    /** Topic exchange all asynchronous events flow through. */
    public static final String EXCHANGE = "tutoring.events";

    // Routing keys
    public static final String RK_ATTENDANCE_MARKED = "attendance.marked";
    public static final String RK_ATTENDANCE_CORRECTED = "attendance.corrected";
    /** Phase C: a PRESENT mark with no active plan for the course; notification flags the admins. */
    public static final String RK_UNENTITLED_ATTENDANCE = "attendance.unentitled";
    public static final String RK_SESSION_CREATED = "session.created";
    public static final String RK_SESSION_CANCELLED = "session.cancelled";
    public static final String RK_SESSION_RESCHEDULED = "session.rescheduled";
    /** A session's teacher was substituted for that session (Phase 23). notification-service tells the roster + both teachers. */
    public static final String RK_TEACHER_SUBSTITUTED = "teacher.substituted";
    public static final String RK_CHANGE_REQUEST_DECIDED = "change.request.decided";
    public static final String RK_SUBSCRIPTION_EXPIRED = "subscription.expired";
    public static final String RK_SUBSCRIPTION_EXPIRING_SOON = "subscription.expiring.soon";
    public static final String RK_SUBSCRIPTION_RENEWAL_REQUESTED = "subscription.renewal.requested";
    public static final String RK_SUBSCRIPTION_RENEWAL_DECIDED = "subscription.renewal.decided";
    /** A family's lesson plan was created or renewed (Phase A); payment-service issues its charge. */
    public static final String RK_SUBSCRIPTION_CREATED = "subscription.created";
    public static final String RK_PAYMENT_RECORDED = "payment.recorded";

    /**
     * Receivables (Phase 19): a charge was issued (a single charge or one installment of a plan).
     * notification-service tells the paying family; the payload carries the payable amount only, never
     * the discount reason.
     */
    public static final String RK_CHARGE_CREATED = "charge.created";

    // Registry events (organization-service, BUILD_PLAN_V3 Phase 02). Consumers declare their own
    // queues from Phase 03 onward; the producer only publishes to these routing keys.
    public static final String RK_ORGANIZATION_CREATED = "organization.created";
    public static final String RK_ORGANIZATION_UPDATED = "organization.updated";
    public static final String RK_BRANCH_CREATED = "branch.created";
    public static final String RK_BRANCH_UPDATED = "branch.updated";

    /**
     * Commercial subscription state (Phase 17). Named {@code saas.*} so it can never be confused on
     * the wire with {@code subscription.*}, which is a family's lesson pack — different money entirely.
     */
    public static final String RK_SAAS_SUBSCRIPTION_CHANGED = "saas.subscription.changed";
    public static final String Q_SAAS_SUBSCRIPTION_CHANGED = "saas.subscription.changed.queue";

    /** Owner-facing billing reminders (Phase H): the trial-ending countdown and the locked notice. */
    public static final String RK_SAAS_BILLING_REMINDER = "saas.billing.reminder";
    public static final String Q_SAAS_BILLING_REMINDER_NOTIFICATION = "saas.billing.reminder.notification.queue";

    // Enrollment usage stream (Phase 18): course-service emits, organization-service counts distinct
    // active students for the allowance gate. course-service also consumes saas.subscription.changed
    // into its entitlement cache.
    public static final String RK_ENROLLMENT_ACTIVATED = "enrollment.activated";
    public static final String RK_ENROLLMENT_ENDED = "enrollment.ended";
    public static final String Q_ENROLLMENT_USAGE = "enrollment.usage.queue";              // organization-service
    public static final String Q_SAAS_SUBSCRIPTION_CHANGED_ENTITLEMENT =
            "saas.subscription.changed.entitlement.queue";                                  // course-service

    // Durable queues (consumer side; one queue per CONSUMER GROUP — attendance.marked has two
    // independent consumers, so each service binds its own queue to the same routing key).
    public static final String Q_ATTENDANCE_MARKED = "attendance.marked.queue"; // subscription-service
    public static final String Q_ATTENDANCE_MARKED_NOTIFICATION = "attendance.marked.notification.queue";
    // Corrections (Phase 15) — same two-consumer shape: subscription applies the pack delta,
    // notification tells the guardians.
    public static final String Q_ATTENDANCE_CORRECTED = "attendance.corrected.queue"; // subscription-service
    public static final String Q_ATTENDANCE_CORRECTED_NOTIFICATION = "attendance.corrected.notification.queue";
    /** Phase C: notification-service consumes attendance.unentitled to flag the admins. */
    public static final String Q_UNENTITLED_ATTENDANCE_NOTIFICATION = "attendance.unentitled.notification.queue";
    /** Phase C (optional): payment-service consumes attendance.unentitled to raise an ad-hoc drop-in charge. */
    public static final String Q_UNENTITLED_ATTENDANCE_CHARGE = "attendance.unentitled.charge.queue";
    public static final String Q_SESSION_CREATED = "session.created.queue";
    public static final String Q_SESSION_CANCELLED = "session.cancelled.queue";
    public static final String Q_SESSION_RESCHEDULED = "session.rescheduled.queue";
    public static final String Q_TEACHER_SUBSTITUTED_NOTIFICATION = "teacher.substituted.notification.queue";
    public static final String Q_CHANGE_REQUEST_DECIDED = "change.request.decided.queue";
    public static final String Q_SUBSCRIPTION_EXPIRED = "subscription.expired.queue";
    public static final String Q_SUBSCRIPTION_EXPIRING_SOON = "subscription.expiring.soon.queue";
    public static final String Q_SUBSCRIPTION_RENEWAL_REQUESTED = "subscription.renewal.requested.queue";
    public static final String Q_SUBSCRIPTION_RENEWAL_DECIDED = "subscription.renewal.decided.queue";
    /** Phase A: payment-service consumes subscription.created here to issue the plan's charge. */
    public static final String Q_SUBSCRIPTION_CREATED_CHARGE = "subscription.created.charge.queue";
    public static final String Q_PAYMENT_RECORDED = "payment.recorded.queue";
    public static final String Q_CHARGE_CREATED_NOTIFICATION = "charge.created.notification.queue";

    private EventChannels() {
    }
}
