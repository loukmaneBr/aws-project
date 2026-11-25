package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by organization-service on {@code organization.updated} when a tenant's registry state
 * changes (name, timezone, or status). Carries the full current state so read-model consumers can
 * upsert idempotently.
 */
public record OrganizationUpdatedEvent(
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

    /** Producer-side constructor: envelope tenant id is the updated organization itself. */
    public OrganizationUpdatedEvent(Long organizationId, String slug, String name, String timezone, String status) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                slug, name, timezone, status);
    }
}
