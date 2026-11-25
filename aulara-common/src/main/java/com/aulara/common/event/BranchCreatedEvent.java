package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by organization-service on {@code branch.created}. {@code organizationId} is the owning
 * tenant (envelope) and {@code branchId} the new branch within it.
 */
public record BranchCreatedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long branchId,
        String name
) implements DomainEvent {

    /** Producer-side constructor. */
    public BranchCreatedEvent(Long organizationId, Long branchId, String name) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                branchId, name);
    }
}
