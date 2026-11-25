package com.aulara.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Published by payment-service on {@code payment.recorded} when an admin records an office payment
 * (cash/card-at-desk/transfer — there is no online gateway). Consumed by notification-service:
 * {@code recipientIds} = the paying student's guardians/self; the ADMIN audit audience is resolved
 * consumer-side, like the broadcast audience.
 *
 * <p>Envelope v2: the leading {@link DomainEvent} fields precede the payload; legacy JSON without
 * them still deserializes (nulls / version 0).
 */
public record PaymentRecordedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        Long paymentId,
        Long subscriptionId,
        Long studentId,
        BigDecimal amount,
        String method,
        LocalDate paidAt,
        List<Long> recipientIds
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request context. */
    public PaymentRecordedEvent(Long paymentId, Long subscriptionId, Long studentId, BigDecimal amount,
                                String method, LocalDate paidAt, List<Long> recipientIds) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), EventEnvelope.currentOrgId(),
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                paymentId, subscriptionId, studentId, amount, method, paidAt, recipientIds);
    }
}
