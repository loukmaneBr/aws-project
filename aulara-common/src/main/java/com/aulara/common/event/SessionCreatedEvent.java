package com.aulara.common.event;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Published by session-service on {@code session.created} when a new session is scheduled.
 * Consumed by notification-service — notifies the course's teacher ("New session: {course}, {date}").
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record SessionCreatedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long sessionId,
        Long courseId,
        String courseName,
        Long teacherId,
        LocalDateTime startTime
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public SessionCreatedEvent(Long sessionId, Long courseId, String courseName, Long teacherId,
                               LocalDateTime startTime) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                sessionId, courseId, courseName, teacherId, startTime);
    }
}
