package com.aulara.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * The envelope-v2 contract every Aulara event record carries (BUILD_PLAN_V3 Phase 01 / council
 * ADR-006): identity for consumer-side dedupe, provenance for tenancy and tracing, and a version
 * for additive evolution. Implemented structurally by each record's leading components.
 *
 * <p>Legacy payloads published before the envelope existed deserialize with {@code null} fields
 * (including a {@code null} {@code eventVersion}); consumers must tolerate both shapes until the
 * fleet is fully rolled. Every field is a reference type so a missing field maps to {@code null}
 * under any Jackson configuration — the tolerance is intrinsic to the contract, not dependent on a
 * consumer disabling {@code FAIL_ON_NULL_FOR_PRIMITIVES}.
 */
public interface DomainEvent {

    /** Unique per published event — the dedupe key for {@code processed_events} inboxes. */
    UUID eventId();

    /** When the fact occurred (producer clock, UTC). */
    Instant occurredAt();

    /** Owning tenant; {@code null} only for pre-tenancy legacy payloads. */
    Long organizationId();

    /** Correlation id of the originating request, if one was in scope. */
    String correlationId();

    /** Envelope version; {@code null} = legacy (pre-envelope) payload, {@code 1} = current. */
    Integer eventVersion();
}
