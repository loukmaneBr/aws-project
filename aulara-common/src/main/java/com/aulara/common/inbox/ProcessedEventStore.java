package com.aulara.common.inbox;

import java.util.UUID;

/**
 * Consumer-side idempotency (inbox) contract: records that a given event has been handled by a
 * given consumer, keyed by {@code (consumer, eventId)}. Duplicate delivery — RabbitMQ is
 * at-least-once — becomes harmless because the second attempt is recognized and skipped.
 *
 * <p>Adoption is per-consumer in BUILD_PLAN_V3 Phase 11; this contract and its JDBC implementation
 * ship in Phase 01 so every consuming service uses one identical, tested mechanism (generalizing
 * the existing {@code processed_attendance} guard).
 *
 * <p><b>Transaction rule:</b> call {@link #markProcessed} inside the same transaction that performs
 * the side effect, so a rolled-back handler also rolls back the dedupe row.
 */
public interface ProcessedEventStore {

    /**
     * Atomically claims {@code eventId} for {@code consumer}.
     *
     * @return {@code true} if this is the first time (the caller should process the event);
     *         {@code false} if it was already recorded (the caller should skip).
     */
    boolean markProcessed(String consumer, UUID eventId, Long organizationId);
}
