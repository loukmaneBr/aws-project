-- Phase A (business-logic plan): couple a family's lesson plan to its receivable so entitlement and
-- money can never drift. subscription-service emits subscription.created; payment-service consumes it
-- and issues exactly one charge.

-- 1) Consumer inbox — message-identity idempotency for event handlers, keyed by (consumer, event_id),
--    mirroring subscription-service V3. Infra table (like the outbox/audit tables): no RLS, always
--    touched by a context-free consumer borrow (app.current_org = 0 maintenance bypass).
CREATE TABLE processed_events (
    consumer        VARCHAR(120) NOT NULL,
    event_id        UUID         NOT NULL,
    organization_id BIGINT,
    processed_at    TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_processed_events UNIQUE (consumer, event_id)
);

-- 2) Link a charge to the subscription that spawned it (NULL for manual and installment charges).
ALTER TABLE charges ADD COLUMN subscription_id BIGINT;

-- 3) Domain guard: at most one *non-void* charge per subscription, per org. This is the second
--    idempotency lock behind the consumer inbox — a re-emitted subscription.created can never issue a
--    second charge. A voided charge is excluded, so a deliberate re-issue after a void stays possible.
CREATE UNIQUE INDEX ux_charge_subscription
    ON charges (organization_id, subscription_id)
    WHERE subscription_id IS NOT NULL AND NOT voided;
