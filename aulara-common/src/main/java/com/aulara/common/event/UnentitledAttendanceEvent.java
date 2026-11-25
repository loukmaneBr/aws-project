package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by subscription-service on {@code attendance.unentitled} (Phase C) when a student is marked
 * PRESENT but the plan can't cover it — either no active plan for that session's course
 * ({@code reason = NO_PLAN}) or the plan has expired ({@code EXPIRED}). Consumed by notification-service,
 * which flags the center's admins so an attended-but-unbilled session is never silent; optionally
 * consumed by payment-service to raise an ad-hoc charge (off by default).
 *
 * <p>The audience is the ADMIN role, resolved consumer-side, so no recipient list travels on the event.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without them
 * still deserializes (nulls / version 0).
 */
public record UnentitledAttendanceEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long sessionId,
        Long courseId,
        Long studentId,
        String reason
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public UnentitledAttendanceEvent(Long sessionId, Long courseId, Long studentId, String reason) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                sessionId, courseId, studentId, reason);
    }
}
