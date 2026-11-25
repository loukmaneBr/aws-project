package com.aulara.common.event;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Published by session-service on {@code session.rescheduled}. The old session row is terminal
 * (RESCHEDULED) and superseded by a new PLANNED row ({@code newSessionId}). Recipients as in
 * {@link SessionCancelledEvent}.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record SessionRescheduledEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long sessionId,
        Long newSessionId,
        Long courseId,
        String courseName,
        LocalDateTime oldStartTime,
        LocalDateTime newStartTime,
        List<Long> recipientIds
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public SessionRescheduledEvent(Long sessionId, Long newSessionId, Long courseId, String courseName,
                                   LocalDateTime oldStartTime, LocalDateTime newStartTime,
                                   List<Long> recipientIds) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                sessionId, newSessionId, courseId, courseName, oldStartTime, newStartTime, recipientIds);
    }
}
