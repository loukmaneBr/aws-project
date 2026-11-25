package com.aulara.course.messaging;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.BranchUpdatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.course.config.RegistryRabbitConfig;
import com.aulara.course.domain.entity.BranchRef;
import com.aulara.course.domain.entity.OrganizationRef;
import com.aulara.course.repository.BranchRefRepository;
import com.aulara.course.repository.OrganizationRefRepository;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains the local organization/branch read-model from registry events, idempotently (the shared
 * inbox skips already-applied events; the upserts are last-writer-wins on the id).
 */
@Component
@RabbitListener(queues = RegistryRabbitConfig.QUEUE)
public class RegistryEventConsumer {

    private static final String CONSUMER = "course-service.registry";

    private final OrganizationRefRepository orgs;
    private final BranchRefRepository branches;
    private final ProcessedEventStore inbox;

    public RegistryEventConsumer(OrganizationRefRepository orgs, BranchRefRepository branches,
                                 ProcessedEventStore inbox) {
        this.orgs = orgs;
        this.branches = branches;
        this.inbox = inbox;
    }

    @RabbitHandler
    @Transactional
    public void on(OrganizationCreatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsertOrg(event.organizationId(), event.slug(), event.name(), event.timezone(), event.status());
        }
    }

    @RabbitHandler
    @Transactional
    public void on(OrganizationUpdatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsertOrg(event.organizationId(), event.slug(), event.name(), event.timezone(), event.status());
        }
    }

    @RabbitHandler
    @Transactional
    public void on(BranchCreatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsertBranch(event.branchId(), event.organizationId(), event.name(), true);
        }
    }

    @RabbitHandler
    @Transactional
    public void on(BranchUpdatedEvent event) {
        if (inbox.markProcessed(CONSUMER, event.eventId(), event.organizationId())) {
            upsertBranch(event.branchId(), event.organizationId(), event.name(), event.active());
        }
    }

    @RabbitHandler(isDefault = true)
    public void other(Object ignored) {
        // no-op
    }

    private void upsertOrg(Long id, String slug, String name, String timezone, String status) {
        orgs.findById(id).ifPresentOrElse(
                ref -> ref.update(slug, name, timezone, status),
                () -> orgs.save(new OrganizationRef(id, slug, name, timezone, status)));
    }

    private void upsertBranch(Long id, Long organizationId, String name, boolean active) {
        branches.findById(id).ifPresentOrElse(
                ref -> ref.update(name, active),
                () -> branches.save(new BranchRef(id, organizationId, name, active)));
    }
}
