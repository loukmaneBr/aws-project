package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by subscription-service on {@code subscription.renewal.decided} when an admin approves
 * or rejects a renewal request. Consumed by notification-service — notifies the requester.
 * {@code newSubscriptionId} is set only on approval.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record RenewalDecidedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long renewalRequestId,
        Long subscriptionId,
        Long newSubscriptionId,
        Long studentId,
        Long requestedByUserId,
        String decision
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public RenewalDecidedEvent(Long renewalRequestId, Long subscriptionId, Long newSubscriptionId,
                               Long studentId, Long requestedByUserId, String decision) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                renewalRequestId, subscriptionId, newSubscriptionId, studentId, requestedByUserId, decision);
    }
}
