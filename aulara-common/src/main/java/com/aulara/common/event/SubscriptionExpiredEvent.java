package com.aulara.common.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by subscription-service on {@code subscription.expired} when a plan expires (by usage
 * or by date). Consumed by notification-service (WARNING).
 *
 * <p>{@code recipientIds} = the student's guardians (minor) or the student themselves (adult),
 * resolved by the producer. Admin-audience fan-out is resolved consumer-side (Step 14), like the
 * broadcast audience.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record SubscriptionExpiredEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long subscriptionId,
        Long studentId,
        List<Long> recipientIds
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public SubscriptionExpiredEvent(Long subscriptionId, Long studentId, List<Long> recipientIds) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                subscriptionId, studentId, recipientIds);
    }
}
