package com.aulara.common.event;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An owner-facing billing reminder for a tenant's Aulara subscription (Phase H): the trial-ending
 * countdown (T-7/T-3/T-1) and the "subscription locked" notice. Named {@code saas.billing.*} so it is
 * never confused with a family's lesson-pack reminders ({@code subscription.*}).
 *
 * <p>Deliberately a reminder, not a state change — the authoritative commercial transition rides
 * {@code saas.subscription.changed}. This event only drives a notification, so notification-service
 * deduplicates it on {@code eventId} the same way it does every other bell.
 */
public record SaasBillingReminderEvent(
        UUID eventId,
        Instant occurredAt,
        Long organizationId,
        String correlationId,
        Integer eventVersion,
        String kind,             // TRIAL_ENDING | LOCKED
        LocalDate referenceDate, // trial end date (TRIAL_ENDING) or the lock date (LOCKED); may be null
        Integer daysRemaining    // days until the trial ends for TRIAL_ENDING; 0 for LOCKED
) implements DomainEvent {

    /** Producer-side constructor: fills the envelope from the current request/job context. */
    public SaasBillingReminderEvent(Long organizationId, String kind, LocalDate referenceDate, Integer daysRemaining) {
        this(EventEnvelope.newEventId(), EventEnvelope.now(), organizationId,
                EventEnvelope.currentCorrelationId(), EventEnvelope.CURRENT_VERSION,
                kind, referenceDate, daysRemaining);
    }
}
