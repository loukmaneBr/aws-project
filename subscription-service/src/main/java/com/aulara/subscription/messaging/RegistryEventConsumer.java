package com.aulara.subscription.messaging;

import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.subscription.config.RabbitConfig;
import com.aulara.subscription.domain.entity.OrganizationRef;
import com.aulara.subscription.repository.OrganizationRefRepository;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains the local {@code organizations_ref} read-model from {@code organization.*} registry events
 * (H3), idempotently (the shared inbox skips already-applied events; the upsert is last-writer-wins on
 * the id). Only the timezone is consumed in practice — it lets the service judge plan expiry/renewal in
 * each org's own calendar day. Runs with no tenant in context; {@code organizations_ref} is outside RLS.
 */
@Component
@RabbitListener(queues = RabbitConfig.REGISTRY_QUEUE)
public class RegistryEventConsumer {

    private static final String CONSUMER = "subscription-service.registry";

    private final OrganizationRefRepository orgs;
    private final ProcessedEventStore inbox;

    public RegistryEventConsumer(OrganizationRefRepository orgs, ProcessedEventStore inbox) {
        this.orgs = orgs;
        this.inbox = inbox;
    }

    @RabbitHandler
    @Transactional
    public void on(OrganizationCreatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsert(event.organizationId(), event.slug(), event.name(), event.timezone(), event.status());
        }
    }

    @RabbitHandler
    @Transactional
    public void on(OrganizationUpdatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsert(event.organizationId(), event.slug(), event.name(), event.timezone(), event.status());
        }
    }

    @RabbitHandler(isDefault = true)
    public void other(Object ignored) {
        // no-op: only organization.* routing keys are bound to this queue
    }

    private void upsert(Long id, String slug, String name, String timezone, String status) {
        orgs.findById(id).ifPresentOrElse(
                ref -> ref.update(slug, name, timezone, status),
                () -> orgs.save(new OrganizationRef(id, slug, name, timezone, status)));
    }
}
