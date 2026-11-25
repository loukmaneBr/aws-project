package com.aulara.notification.messaging;

import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.notification.config.RabbitConfig;
import com.aulara.notification.domain.OrganizationRef;
import com.aulara.notification.repository.OrganizationRefRepository;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Maintains the local organization read-model from registry events, idempotently (the shared inbox
 * skips already-applied events; the upsert is last-writer-wins on the id). Its one job here is to
 * keep each org's display name current so outbound email can name the sending organization.
 */
@Component
@RabbitListener(queues = RabbitConfig.REGISTRY_QUEUE)
public class RegistryEventConsumer {

    private static final String CONSUMER = "notification-service.registry";

    private final OrganizationRefRepository orgs;
    private final ProcessedEventStore inbox;

    public RegistryEventConsumer(OrganizationRefRepository orgs, ProcessedEventStore inbox) {
        this.orgs = orgs;
        this.inbox = inbox;
    }

    @RabbitHandler
    public void on(OrganizationCreatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsert(event.organizationId(), event.slug(), event.name());
        }
    }

    @RabbitHandler
    public void on(OrganizationUpdatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsert(event.organizationId(), event.slug(), event.name());
        }
    }

    @RabbitHandler(isDefault = true)
    public void other(Object ignored) {
        // no-op — only organization.* events are bound to the registry queue
    }

    private void upsert(Long id, String slug, String name) {
        OrganizationRef ref = orgs.findById(id)
                .map(existing -> {
                    existing.update(slug, name);
                    return existing;
                })
                .orElseGet(() -> new OrganizationRef(id, slug, name));
        orgs.save(ref);
    }
}
