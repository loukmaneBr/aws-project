package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by course-service when a student becomes ACTIVE in a course (Phase 18). Consumed by
 * organization-service to maintain the active-student usage counter that feeds the allowance gate.
 *
 * <p>Publish-in-path by decision: usage tolerates a lost event because the nightly reconciliation
 * against course-service's authoritative count heals any drift. The counter is advisory-fast; the
 * reconciliation is correct. (Documented trade-off — the outbox is reserved for money/entitlement
 * <em>state</em>, not the usage stream.)
 *
 * <p>Counting is by distinct <em>student</em>, not enrollment: a student in three courses is one active
 * student. The event carries {@code courseId} so the consumer can maintain that set precisely.
 */
public record EnrollmentActivatedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long studentId,
        Long courseId
) implements DomainEvent {

    public EnrollmentActivatedEvent(Long organizationId, Long studentId, Long courseId) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION, studentId, courseId);
    }
}
