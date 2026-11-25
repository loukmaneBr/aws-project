package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by organization-service on {@code organization.created} when a tenant is provisioned.
 * Consumed from Phase 03 onward by services that keep a local registry read-model (slug/status/
 * timezone) so they never call the control plane on hot paths.
 *
 * <p>Here {@code organizationId} is the subject <em>and</em> the envelope tenant — a registry event
 * is about the organization it names.
 */
public record OrganizationCreatedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        String slug,
        String name,
        String timezone,
        String status
) implements DomainEvent {

    /** Producer-side constructor: envelope tenant id is the created organization itself. */
    public OrganizationCreatedEvent(Long organizationId, String slug, String name, String timezone, String status) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                slug, name, timezone, status);
    }
}
