package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by subscription-service on {@code subscription.renewal.requested} when a parent or an
 * adult student asks to renew a plan ("the center will confirm shortly"). Consumed by
 * notification-service — the audience is the ADMIN role, resolved consumer-side.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record RenewalRequestedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long renewalRequestId,
        Long subscriptionId,
        Long studentId,
        Long requestedByUserId
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public RenewalRequestedEvent(Long renewalRequestId, Long subscriptionId, Long studentId,
                                 Long requestedByUserId) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                renewalRequestId, subscriptionId, studentId, requestedByUserId);
    }
}
