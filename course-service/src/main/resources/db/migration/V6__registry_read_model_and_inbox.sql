-- Phase 06. Local read-model of the tenant registry — organizations and their branches — fed by
-- registry events, so course-service validates a course's branch_id without calling the control
-- plane. Plus the shared consumer inbox for idempotent event handling.
CREATE TABLE organizations_ref (
    id         BIGINT       PRIMARY KEY,
    slug       VARCHAR(50)  NOT NULL,
    name       VARCHAR(255) NOT NULL,
    timezone   VARCHAR(64)  NOT NULL,
    status     VARCHAR(12)  NOT NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT now()
);
CREATE INDEX idx_organizations_ref_slug ON organizations_ref (slug);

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
