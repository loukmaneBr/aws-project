package com.aulara.common.event;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Published by session-service on {@code teacher.substituted} when a session's teacher is replaced for
 * that one session (Phase 23, Scenario G). Consumed by notification-service to tell the roster's
 * students/guardians and <b>both</b> teachers (the one stepping out and the one stepping in).
 *
 * <p>{@code originalTeacherId} is the teacher the session had before this substitution (preserved for
 * audit); {@code substituteTeacherId} is who now teaches it. {@code recipientIds} is the producer-embedded
 * fan-out.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without them
 * still deserializes (nulls / version 0).
 */
public record TeacherSubstitutedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long sessionId,
        Long courseId,
        String courseName,
        Long originalTeacherId,
        Long substituteTeacherId,
        LocalDateTime startTime,
        List<Long> recipientIds
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public TeacherSubstitutedEvent(Long sessionId, Long courseId, String courseName, Long originalTeacherId,
                                   Long substituteTeacherId, LocalDateTime startTime, List<Long> recipientIds) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                sessionId, courseId, courseName, originalTeacherId, substituteTeacherId, startTime, recipientIds);
    }
}
