-- Phase 12. Transactional outbox: money/entitlement events are written here in the domain
-- transaction (not published in-path), then delivered by the republisher poller with broker
-- confirms. A rollback discards the row with the domain change (no phantom event); a broker outage
-- cannot lose a committed fact. See aulara-common com.aulara.common.outbox.*.
CREATE TABLE outbox_events (
    id              BIGSERIAL    PRIMARY KEY,
    event_id        UUID         NOT NULL,
    event_type      VARCHAR(255) NOT NULL,
    routing_key     VARCHAR(120) NOT NULL,
    payload         TEXT         NOT NULL,
    correlation_id  VARCHAR(64),
    organization_id BIGINT,
    status          VARCHAR(12)  NOT NULL DEFAULT 'PENDING',
    attempts        INT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
    sent_at         TIMESTAMP
);

-- The drainer scans PENDING rows oldest-first; this index keeps that scan off the full table.
CREATE INDEX idx_outbox_pending ON outbox_events (status, created_at);
