package com.aulara.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Published by subscription-service on {@code subscription.created} when a family's lesson plan (a
 * forfait) is created or renewed. Consumed by payment-service, which issues the matching receivable
 * (a {@code charge}) <b>exactly once</b> — coupling entitlement to money so the two can never drift
 * (business-logic plan, Phase A).
 *
 * <p>This is the family's lesson money, deliberately namespaced {@code subscription.*} — never
 * {@code saas.*}, which is the center's Aulara bill, different money entirely.
 *
 * <p>{@code courseId} is {@code null} until per-course plans land (Phase B); it rides the envelope now
 * so the schema stays stable. {@code amount} is the plan price and {@code dueDate} is when the family
 * owes it (the plan start). {@code createdByUserId} attributes the charge to the admin who sold/renewed
 * the plan. Recipients are resolved consumer-side.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without them
 * still deserializes (nulls / version 0).
 */
public record SubscriptionCreatedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long subscriptionId,
        Long studentId,
        Long courseId,
        BigDecimal amount,
        LocalDate dueDate,
        Long createdByUserId
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public SubscriptionCreatedEvent(Long subscriptionId, Long studentId, Long courseId, BigDecimal amount,
                                    LocalDate dueDate, Long createdByUserId) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                subscriptionId, studentId, courseId, amount, dueDate, createdByUserId);
    }
}
