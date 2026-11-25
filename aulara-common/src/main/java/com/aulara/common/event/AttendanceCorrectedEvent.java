package com.aulara.common.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by session-service when an admin corrects a finalized attendance record (Phase 15).
 * Consumed by subscription-service (apply the pack delta between the two statuses) and
 * notification-service (tell the student's guardians the record changed).
 *
 * <p><b>The correction id is the event id.</b> Corrections are money-adjacent — a replayed event must
 * never refund or deduct twice — and the consumer inbox already dedupes on {@code eventId}. Making the
 * client-supplied {@code correctionId} the event id means that one mechanism covers both broker
 * redelivery and a client retrying the same correction: they are the same event by construction.
 *
 * <p>{@code recipientIds} are resolved by the producer (guardians of a minor, the student themselves
 * for an adult) so notification-service never calls back. Statuses are {@code PRESENT}, {@code ABSENT}
 * or {@code LATE}. {@code reason} is deliberately <b>not</b> carried: it is internal audit detail and
 * must not reach a guardian-facing notification.
 */
public record AttendanceCorrectedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long sessionId,
        Long studentId,
        String oldStatus,
        String newStatus,
        Long correctedByUserId,
        List<Long> recipientIds
) implements DomainEvent {

    /**
     * Producer-side constructor: fills the envelope from the current request context, using the
     * correction's own id as the event id so a replay is recognized as the same correction.
     */
    public AttendanceCorrectedEvent(UUID correctionId, Long sessionId, Long studentId,
                                    String oldStatus, String newStatus, Long correctedByUserId,
                                    List<Long> recipientIds) {
        this(correctionId, EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                sessionId, studentId, oldStatus, newStatus, correctedByUserId, recipientIds);
    }
}
