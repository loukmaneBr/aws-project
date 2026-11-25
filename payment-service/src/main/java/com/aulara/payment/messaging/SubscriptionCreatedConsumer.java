package com.aulara.payment.messaging;

import com.aulara.common.event.SubscriptionCreatedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import com.aulara.common.messaging.EventChannels;
import com.aulara.payment.service.ChargeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phase A — turns a family's new or renewed lesson plan into its receivable. On {@code subscription.created}
 * from subscription-service, issues exactly one charge for the plan price so entitlement and money are one
 * truth. Idempotent under RabbitMQ's at-least-once delivery by two independent locks (the same shape as the
 * attendance consumer): the shared consumer inbox skips an exact redelivery (same {@code eventId}); the
 * domain guard in {@link ChargeService#createFromSubscription} (backed by {@code ux_charge_subscription})
 * ensures one non-void charge per subscription even if the event is re-emitted. Both run in the one listener
 * transaction, so a rollback undoes them together.
 *
 * <p>Gated by {@code aulara.plan.auto-charge} (on by default) so it can be dark-launched or rolled back
 * without a deploy.
 */
@Component
@ConditionalOnProperty(name = "aulara.plan.auto-charge", havingValue = "true", matchIfMissing = true)
public class SubscriptionCreatedConsumer {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionCreatedConsumer.class);
    private static final String CONSUMER = "payment-service.subscription-created";

    private final ProcessedEventStore inbox;
    private final ChargeService charges;
    private final TenantFallbackPolicy tenantFallback;

    public SubscriptionCreatedConsumer(ProcessedEventStore inbox, ChargeService charges,
                                       TenantFallbackPolicy tenantFallback) {
        this.inbox = inbox;
        this.charges = charges;
        this.tenantFallback = tenantFallback;
    }

    @RabbitListener(queues = EventChannels.Q_SUBSCRIPTION_CREATED_CHARGE)
    @Transactional
    public void handle(SubscriptionCreatedEvent event) {
        log.info("consuming subscription.created -> {}", event);
        // M1: org from the event envelope; a missing org fails closed in prod (TenantFallbackPolicy), and
        // resolves to the default org only under an explicit dev/test profile.
        long orgId = tenantFallback.resolve(event.organizationId());
        // M2: scope this charge-writing consumer to the event's org so RLS also applies on this money
        // path, not just the explicit organizationId. Set before the first DB touch; cleared in finally.
        TenantContext.set(orgId);
        try {
            if (event.eventId() != null && !inbox.markProcessed(CONSUMER, event.eventId(), orgId)) {
                log.info("duplicate delivery (eventId {}) — skipped by inbox", event.eventId());
                return;
            }
            charges.createFromSubscription(event);
        } finally {
            TenantContext.clear();
        }
    }
}
