package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by session-service on {@code change.request.decided} when an admin approves or rejects
 * a teacher's session change request. Consumed by notification-service — notifies the requesting
 * teacher. {@code type} = CANCEL|RESCHEDULE, {@code decision} = APPROVED|REJECTED.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record ChangeRequestDecidedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long changeRequestId,
        Long sessionId,
        Long courseId,
        String courseName,
        Long requestedByTeacherId,
        String type,
        String decision
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public ChangeRequestDecidedEvent(Long changeRequestId, Long sessionId, Long courseId, String courseName,
                                     Long requestedByTeacherId, String type, String decision) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                changeRequestId, sessionId, courseId, courseName, requestedByTeacherId, type, decision);
    }
}
