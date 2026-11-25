package com.aulara.payment.messaging;

import com.aulara.common.event.PaymentRecordedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.outbox.OutboxPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Publishes the payment (money) event through the transactional outbox (Phase 12): the append shares
 * the payment's domain transaction, so a recorded payment's event is never lost to a broker outage
 * and never emitted for a rolled-back payment. Delivery is the republisher's job.
 */
@Component
public class PaymentEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventPublisher.class);

    private final OutboxPublisher outbox;

    public PaymentEventPublisher(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void publishRecorded(PaymentRecordedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_PAYMENT_RECORDED, event);
        outbox.publish(EventChannels.RK_PAYMENT_RECORDED, event);
    }
}
