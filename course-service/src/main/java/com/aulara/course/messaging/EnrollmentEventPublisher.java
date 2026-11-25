package com.aulara.course.messaging;

import com.aulara.common.event.EnrollmentActivatedEvent;
import com.aulara.common.event.EnrollmentEndedEvent;
import com.aulara.common.messaging.EventChannels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Emits the enrollment usage stream (Phase 18) that organization-service counts into an active-student
 * total.
 *
 * <p><b>Publish-in-path by decision</b> — not the transactional outbox. Usage is self-healing: the
 * nightly reconciliation recomputes it from course-service's authoritative enrollment table, so a lost
 * event costs at most a few hours of counter drift, never a wrong bill. Reserving the outbox for
 * money/entitlement <em>state</em> (Phase 12) keeps that machinery focused where loss is unacceptable.
 */
@Component
public class EnrollmentEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(EnrollmentEventPublisher.class);

    private final RabbitTemplate rabbit;

    public EnrollmentEventPublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    public void publishActivated(EnrollmentActivatedEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_ENROLLMENT_ACTIVATED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ENROLLMENT_ACTIVATED, event);
    }

    public void publishEnded(EnrollmentEndedEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_ENROLLMENT_ENDED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ENROLLMENT_ENDED, event);
    }
}
