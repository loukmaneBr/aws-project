package com.aulara.common.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by session-service on {@code attendance.marked} when a teacher finalizes attendance —
 * one event per marked record. Consumed by subscription-service (deduct a session on PRESENT) and
 * notification-service (alert the student's recipients on ABSENT).
 *
 * <p>{@code courseId} is the session's course (Phase B): subscription-service deducts from the
 * student's plan <b>for that course</b>, so attending one course never drains another course's pack.
 * It is {@code null} on legacy pre-Phase-B events, which the consumer treats as course-agnostic.
 *
 * <p>{@code recipientIds} are that student's notification recipients (guardians for a minor, the
 * student themselves for an adult), resolved by the producer so notification-service never calls
 * back. {@code status} is one of {@code PRESENT}, {@code ABSENT}, {@code LATE}.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record AttendanceMarkedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long sessionId,
        Long courseId,
        Long studentId,
        List<Long> recipientIds,
        String status
) implements DomainEvent {

    /** Producer-side constructor (Phase B): the session's course lets subscription-service deduct the right plan. */
    public AttendanceMarkedEvent(Long sessionId, Long courseId, Long studentId, List<Long> recipientIds, String status) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                sessionId, courseId, studentId, recipientIds, status);
    }

    /** Legacy course-less convenience — retained for pre-Phase-B callers/tests; {@code courseId} is null. */
    public AttendanceMarkedEvent(Long sessionId, Long studentId, List<Long> recipientIds, String status) {
        this(sessionId, null, studentId, recipientIds, status);
    }
}
