package com.aulara.common.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Published by subscription-service on {@code subscription.expiring.soon} when a plan enters the
 * EXPIRING_SOON window (endDate near or few sessions left). Consumed by notification-service
 * (WARNING). {@code recipientIds} as in {@link SubscriptionExpiredEvent}.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record SubscriptionExpiringSoonEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long subscriptionId,
        Long studentId,
        LocalDate endDate,
        Integer sessionsLeft,
        List<Long> recipientIds
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public SubscriptionExpiringSoonEvent(Long subscriptionId, Long studentId, LocalDate endDate,
                                         Integer sessionsLeft, List<Long> recipientIds) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                subscriptionId, studentId, endDate, sessionsLeft, recipientIds);
    }
}
