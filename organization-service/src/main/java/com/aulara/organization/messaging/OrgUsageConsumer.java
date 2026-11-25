package com.aulara.organization.messaging;

import com.aulara.common.event.EnrollmentActivatedEvent;
import com.aulara.common.event.EnrollmentEndedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.common.security.TenantContext;
import com.aulara.common.messaging.EventChannels;
import com.aulara.organization.service.OrgUsageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Counts the enrollment stream into active-student usage (Phase 18), inbox-deduped so an at-least-once
 * redelivery cannot double-count. The events are publish-in-path, so one can be lost outright — that is
 * fine: the nightly reconciliation recomputes the truth. Dedup guards the common case (redelivery)
 * without pretending the stream is lossless.
 */
@Component
@RabbitListener(queues = EventChannels.Q_ENROLLMENT_USAGE)
public class OrgUsageConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrgUsageConsumer.class);
    private static final String CONSUMER = "organization-service.usage";

    private final ProcessedEventStore inbox;
    private final OrgUsageService usage;

    public OrgUsageConsumer(ProcessedEventStore inbox, OrgUsageService usage) {
        this.inbox = inbox;
        this.usage = usage;
    }

    @RabbitHandler
    @Transactional
    public void on(EnrollmentActivatedEvent event) {
        // M2: scope the usage-mirror writes to the event's org so RLS applies (org_active_enrollments and
        // org_usage are FORCE-RLS tables); the cross-org reconcile job keeps the context-free bypass.
        TenantContext.set(event.organizationId());
        try {
            if (event.eventId() == null || inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
                usage.applyActivated(event.organizationId(), event.studentId(), event.courseId());
            }
        } finally {
            TenantContext.clear();
        }
    }

    @RabbitHandler
    @Transactional
    public void on(EnrollmentEndedEvent event) {
        TenantContext.set(event.organizationId());
        try {
            if (event.eventId() == null || inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
                usage.applyEnded(event.organizationId(), event.studentId(), event.courseId());
            }
        } finally {
            TenantContext.clear();
        }
    }

    @RabbitHandler(isDefault = true)
    public void other(Object ignored) {
        // no-op: the queue binds only enrollment.* but a default handler keeps an unexpected type quiet
    }
}
