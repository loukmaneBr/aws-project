package com.aulara.common.event;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Published by session-service on {@code session.cancelled}. Consumed by notification-service,
 * which fans out one notification per recipient. {@code recipientIds} = every enrolled student's
 * notification recipients (guardians for minors, the student for adults) plus the teacher,
 * resolved and de-duplicated by the producer.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record SessionCancelledEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long sessionId,
        Long courseId,
        String courseName,
        LocalDateTime startTime,
        List<Long> recipientIds
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public SessionCancelledEvent(Long sessionId, Long courseId, String courseName,
                                 LocalDateTime startTime, List<Long> recipientIds) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                sessionId, courseId, courseName, startTime, recipientIds);
    }
}
