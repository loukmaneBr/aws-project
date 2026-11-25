-- Phase 07. Local read-model of the tenant registry — organizations (for the timezone used by the
-- today/upcoming/past scopes) and branches — fed by registry events. Plus the shared consumer inbox.
CREATE TABLE organizations_ref (
    id         BIGINT       PRIMARY KEY,
    slug       VARCHAR(50)  NOT NULL,
    name       VARCHAR(255) NOT NULL,
    timezone   VARCHAR(64)  NOT NULL,
    status     VARCHAR(12)  NOT NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT now()
);

CREATE TABLE branch_refs (
    id              BIGINT       PRIMARY KEY,
    organization_id BIGINT       NOT NULL,
    name            VARCHAR(255) NOT NULL,
    active          BOOLEAN      NOT NULL,
    updated_at      TIMESTAMP    NOT NULL DEFAULT now()
);
CREATE INDEX idx_branch_refs_org ON branch_refs (organization_id);

CREATE TABLE processed_events (
    consumer        VARCHAR(120) NOT NULL,
    event_id        UUID         NOT NULL,
    organization_id BIGINT,
    processed_at    TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_processed_events UNIQUE (consumer, event_id)
);
