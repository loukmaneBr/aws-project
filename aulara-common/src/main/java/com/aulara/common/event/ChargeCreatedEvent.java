package com.aulara.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Published by payment-service on {@code charge.created} when a receivable is issued — a single charge
 * or one installment of a plan (Phase 19). Consumed by notification-service to tell the paying family a
 * new charge is due.
 *
 * <p>The {@code amount} carried here is the <b>payable</b> — gross minus any issue-time discount, i.e.
 * exactly what the family owes. The discount's internal {@code reason} is deliberately <b>absent</b>
 * from the event (parent-invisible per the owner's rule), so it can never leak into a guardian-facing
 * message. {@code installmentNumber}/{@code installmentCount} are set for a plan's charges (1..N) and
 * {@code null} for a standalone charge, letting the consumer phrase "installment 2 of 3".
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without them
 * still deserializes (nulls / version 0).
 */
public record ChargeCreatedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long chargeId,
        Long studentId,
        String chargeType,
        BigDecimal amount,
        String currency,
        LocalDate dueDate,
        Integer installmentNumber,
        Integer installmentCount,
        List<Long> recipientIds
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public ChargeCreatedEvent(Long chargeId, Long studentId, String chargeType, BigDecimal amount, String currency,
                              LocalDate dueDate, Integer installmentNumber, Integer installmentCount,
                              List<Long> recipientIds) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                chargeId, studentId, chargeType, amount, currency, dueDate,
                installmentNumber, installmentCount, recipientIds);
    }
}
