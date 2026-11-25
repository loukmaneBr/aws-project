package com.aulara.common.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Published by organization-service when a tenant's <em>commercial</em> subscription changes state
 * (Phase 17) — trial lapsing, an invoice settling, an operator suspending or restoring a centre.
 *
 * <p>This is about what a centre owes Aulara. It has nothing to do with a family's lesson pack in
 * subscription-service, whose events are {@code subscription.*}; this one is {@code saas.subscription.*}
 * precisely so the two can never be mistaken for each other on the wire.
 *
 * <p>Rides the transactional outbox: a commercial state change that committed must not be lost
 * because the broker was down, since Phase 18's entitlement cache is derived from these events.
 */
public record SaasSubscriptionChangedEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        String previousStatus,
        String newStatus,
        String bandCode,
        Integer maxActiveStudents,
        LocalDate trialEndsAt,
        String reason,
        /** The band's teacher limit (V17). Absent (null) on events published before it existed. */
        Integer maxActiveTeachers
) implements DomainEvent {

    /** The shape before the teacher limit existed — kept so older producers, consumers and tests still compile. */
    public SaasSubscriptionChangedEvent(UUID eventId, Instant occurredAt, Long organizationId, String correlationId,
                                        Integer eventVersion, String previousStatus, String newStatus,
                                        String bandCode, Integer maxActiveStudents, LocalDate trialEndsAt,
                                        String reason) {
        this(eventId, occurredAt, organizationId, correlationId, eventVersion, previousStatus, newStatus,
                bandCode, maxActiveStudents, trialEndsAt, reason, null);
    }

    /** Producer-side constructor: fills the envelope from the current request context. */
    public SaasSubscriptionChangedEvent(Long organizationId, String previousStatus, String newStatus,
                                        String bandCode, Integer maxActiveStudents, LocalDate trialEndsAt,
                                        String reason) {
        this(organizationId, previousStatus, newStatus, bandCode, maxActiveStudents, null, trialEndsAt, reason);
    }

    /** Producer-side constructor carrying both limits. */
    public SaasSubscriptionChangedEvent(Long organizationId, String previousStatus, String newStatus,
                                        String bandCode, Integer maxActiveStudents, Integer maxActiveTeachers,
                                        LocalDate trialEndsAt, String reason) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                previousStatus, newStatus, bandCode, maxActiveStudents, trialEndsAt, reason, maxActiveTeachers);
    }
}
