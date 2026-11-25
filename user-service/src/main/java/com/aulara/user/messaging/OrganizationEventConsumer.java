package com.aulara.user.messaging;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.BranchUpdatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.user.config.RegistryRabbitConfig;
import com.aulara.user.domain.entity.BranchRef;
import com.aulara.user.domain.entity.OrganizationRef;
import com.aulara.user.repository.BranchRefRepository;
import com.aulara.user.repository.OrganizationRefRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains the local {@code organizations_ref} read-model from registry events, idempotently: the
 * shared inbox skips any event already applied (RabbitMQ is at-least-once), and the upsert itself is
 * last-writer-wins on the organization id.
 */
@Component
@RabbitListener(queues = RegistryRabbitConfig.QUEUE)
public class OrganizationEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrganizationEventConsumer.class);
    private static final String CONSUMER = "user-service.organization-registry";

    private final OrganizationRefRepository refs;
    private final BranchRefRepository branchRefs;
    private final ProcessedEventStore inbox;

    public OrganizationEventConsumer(OrganizationRefRepository refs, BranchRefRepository branchRefs,
                                     ProcessedEventStore inbox) {
        this.refs = refs;
        this.branchRefs = branchRefs;
        this.inbox = inbox;
    }

    @RabbitHandler
    @Transactional
    public void on(OrganizationCreatedEvent event) {
        if (!inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            return;
        }
        upsert(event.organizationId(), event.slug(), event.name(), event.timezone(), event.status());
        log.info("registry read-model: organization {} created ({})", event.organizationId(), event.slug());
    }

    @RabbitHandler
    @Transactional
    public void on(OrganizationUpdatedEvent event) {
        if (!inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            return;
        }
        upsert(event.organizationId(), event.slug(), event.name(), event.timezone(), event.status());
        log.info("registry read-model: organization {} updated (status {})", event.organizationId(), event.status());
    }

    @RabbitHandler
    @Transactional
    public void on(BranchCreatedEvent event) {
        if (!inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            return;
        }
        upsertBranch(event.branchId(), event.organizationId(), event.name(), true);
        log.info("registry read-model: branch {} created in organization {}",
                event.branchId(), event.organizationId());
    }

    @RabbitHandler
    @Transactional
    public void on(BranchUpdatedEvent event) {
        if (!inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            return;
        }
        upsertBranch(event.branchId(), event.organizationId(), event.name(), event.active());
        log.info("registry read-model: branch {} updated in organization {}",
                event.branchId(), event.organizationId());
    }

    /** Ignore other event types delivered to a shared listener (there are none today). */
    @RabbitHandler(isDefault = true)
    public void other(Object ignored) {
        // no-op
    }

    private void upsertBranch(Long id, Long organizationId, String name, boolean active) {
        branchRefs.findById(id).ifPresentOrElse(
                ref -> ref.update(name, active),
                () -> branchRefs.save(new BranchRef(id, organizationId, name, active)));
    }

    private void upsert(Long id, String slug, String name, String timezone, String status) {
        refs.findById(id).ifPresentOrElse(
                ref -> ref.update(slug, name, timezone, status),
                () -> refs.save(new OrganizationRef(id, slug, name, timezone, status)));
    }
}
