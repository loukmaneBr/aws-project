-- Phase 03. A local read-model of the tenant registry, fed by organization.* events, so this
-- service resolves slug / status / timezone without calling the control plane (ADR-004). Plus the
-- shared consumer inbox that makes event handling idempotent (generalized in Phase 11).
CREATE TABLE organizations_ref (
    id         BIGINT       PRIMARY KEY,
    slug       VARCHAR(50)  NOT NULL,
    name       VARCHAR(255) NOT NULL,
    timezone   VARCHAR(64)  NOT NULL,
    status     VARCHAR(12)  NOT NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT now()
);
CREATE INDEX idx_organizations_ref_slug ON organizations_ref (slug);

CREATE TABLE processed_events (
    consumer        VARCHAR(120) NOT NULL,
    event_id        UUID         NOT NULL,
    organization_id BIGINT,
    processed_at    TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_processed_events UNIQUE (consumer, event_id)
);
