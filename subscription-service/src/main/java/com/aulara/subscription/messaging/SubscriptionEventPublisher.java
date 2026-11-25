package com.aulara.subscription.messaging;

import com.aulara.common.event.RenewalDecidedEvent;
import com.aulara.common.event.RenewalRequestedEvent;
import com.aulara.common.event.SubscriptionCreatedEvent;
import com.aulara.common.event.SubscriptionExpiredEvent;
import com.aulara.common.event.SubscriptionExpiringSoonEvent;
import com.aulara.common.event.UnentitledAttendanceEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.outbox.OutboxPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Publishes subscription (entitlement) events through the transactional outbox (Phase 12): each call
 * appends a row in the caller's domain transaction, so the event shares its atomic fate — never lost
 * to a broker outage, never emitted for a rolled-back change. Delivery is the republisher's job.
 * Every append is logged — event paths are the hardest to debug in production (blueprint §14.6).
 */
@Component
public class SubscriptionEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionEventPublisher.class);

    private final OutboxPublisher outbox;

    public SubscriptionEventPublisher(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void publishExpired(SubscriptionExpiredEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_SUBSCRIPTION_EXPIRED, event);
        outbox.publish(EventChannels.RK_SUBSCRIPTION_EXPIRED, event);
    }

    public void publishExpiringSoon(SubscriptionExpiringSoonEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_SUBSCRIPTION_EXPIRING_SOON, event);
        outbox.publish(EventChannels.RK_SUBSCRIPTION_EXPIRING_SOON, event);
    }

    public void publishRenewalRequested(RenewalRequestedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_SUBSCRIPTION_RENEWAL_REQUESTED, event);
        outbox.publish(EventChannels.RK_SUBSCRIPTION_RENEWAL_REQUESTED, event);
    }

    public void publishRenewalDecided(RenewalDecidedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_SUBSCRIPTION_RENEWAL_DECIDED, event);
        outbox.publish(EventChannels.RK_SUBSCRIPTION_RENEWAL_DECIDED, event);
    }

    /** Phase A: a plan was created or renewed — payment-service issues its charge. */
    public void publishCreated(SubscriptionCreatedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_SUBSCRIPTION_CREATED, event);
        outbox.publish(EventChannels.RK_SUBSCRIPTION_CREATED, event);
    }

    /** Phase C: a PRESENT mark with no active plan for the course — notification flags the admins. */
    public void publishUnentitledAttendance(UnentitledAttendanceEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_UNENTITLED_ATTENDANCE, event);
        outbox.publish(EventChannels.RK_UNENTITLED_ATTENDANCE, event);
    }
}
