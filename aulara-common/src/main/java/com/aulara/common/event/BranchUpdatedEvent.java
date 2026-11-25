package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by organization-service on {@code branch.updated} when a branch's name or active flag
 * changes.
 */
public record BranchUpdatedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long branchId,
        String name,
        boolean active
) implements DomainEvent {

    /** Producer-side constructor. */
    public BranchUpdatedEvent(Long organizationId, Long branchId, String name, boolean active) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                branchId, name, active);
    }
}
