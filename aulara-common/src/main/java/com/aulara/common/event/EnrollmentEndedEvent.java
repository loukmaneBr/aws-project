package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by course-service when a student's ACTIVE enrollment ends (withdrawal) — the counterpart
 * to {@link EnrollmentActivatedEvent}, Phase 18. Removes that (student, course) from the usage set;
 * the student still counts as active while any other ACTIVE enrollment remains.
 */
public record EnrollmentEndedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long studentId,
        Long courseId
) implements DomainEvent {

    public EnrollmentEndedEvent(Long organizationId, Long studentId, Long courseId) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION, studentId, courseId);
    }
}
