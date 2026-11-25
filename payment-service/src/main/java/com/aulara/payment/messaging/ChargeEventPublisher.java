package com.aulara.payment.messaging;

import com.aulara.common.event.ChargeCreatedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.outbox.OutboxPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Publishes {@code charge.created} through the transactional outbox (Phase 12 rails): the append shares
 * the charge's transaction, so a rolled-back issuance emits nothing and a committed one is never lost.
 * The payload carries the payable amount only — the discount reason never rides this event.
 */
@Component
public class ChargeEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ChargeEventPublisher.class);

    private final OutboxPublisher outbox;

    public ChargeEventPublisher(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void publishCreated(ChargeCreatedEvent event) {
        log.info("outbox <- {} : charge {}", EventChannels.RK_CHARGE_CREATED, event.chargeId());
        outbox.publish(EventChannels.RK_CHARGE_CREATED, event);
    }
}
