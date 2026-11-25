-- Phase 26 — uniform audit trail. Append-only by discipline: the application only ever INSERTs
-- (AuditRecorder) and SELECTs (AuditQuery) — there is no update/delete path in code. Written inside
-- the mutating transaction, so an audited change and its record commit or roll back together.
CREATE TABLE audit_log (
    id              BIGSERIAL     PRIMARY KEY,
    organization_id BIGINT,
    actor_user_id   BIGINT,
    actor_role      VARCHAR(20),
    action          VARCHAR(80)   NOT NULL,
    entity_type     VARCHAR(60)   NOT NULL,
    entity_id       VARCHAR(64),
    summary         VARCHAR(1000),
    reason          VARCHAR(1000),
    at              TIMESTAMP     NOT NULL DEFAULT now()
);
-- The audit query scans one org's trail newest-first.
CREATE INDEX idx_audit_org_at ON audit_log (organization_id, at DESC);
