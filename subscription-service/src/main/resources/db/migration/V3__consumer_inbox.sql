-- Phase 11. The shared consumer inbox: message-identity idempotency for event handlers, keyed by
-- (consumer, event_id). RabbitMQ is at-least-once, so an exact redelivery of the same event is
-- recognized and skipped. This is distinct from the domain-level processed_attendance guard, which
-- dedupes by (session, student): two locks, two purposes — the inbox guards message identity, the
-- domain guard guards the business fact. See docs/TENANCY.md / BUILD_PLAN_V3 Phase 11.
CREATE TABLE processed_events (
    consumer        VARCHAR(120) NOT NULL,
    event_id        UUID         NOT NULL,
    organization_id BIGINT,
    processed_at    TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_processed_events UNIQUE (consumer, event_id)
);
