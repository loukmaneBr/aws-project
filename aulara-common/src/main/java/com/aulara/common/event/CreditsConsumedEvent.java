package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * RESERVED SCAFFOLD (Phase 18). Message credits are the second approved entitlement, but there is no
 * consumption path yet — real SMS/email dispatch is a later phase. This contract exists now only so
 * that when credit consumption is switched on, the event it emits is already the agreed shape and no
 * consumer has to be retrofitted. Nothing publishes it today.
 */
public record CreditsConsumedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Integer credits,
        String reason
) implements DomainEvent {

    public CreditsConsumedEvent(Long organizationId, Integer credits, String reason) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION, credits, reason);
    }
}
