-- H3 (docs/BACKEND_REVIEW.md): subscription-service must derive "today" in each org's own timezone when
-- deciding plan expiry / expiring-soon / renewal start — it previously used the server zone, flipping a
-- PACK/MONTHLY plan to EXPIRED a calendar day early or late for an org whose zone differs from the host,
-- which in turn drives attendance entitlement, PACK decrement eligibility and the unentitled flag.
--
-- Local read-model of the tenant registry, fed by organization.* events (identical shape to the
-- organizations_ref table in course-/session-service). It is a CROSS-TENANT reference keyed by the org
-- id itself (no organization_id column), so it is deliberately OUTSIDE Row-Level Security — like the
-- other *_ref / infra tables — and the registry consumer writes it with no tenant in context.
CREATE TABLE organizations_ref (
    id         BIGINT       PRIMARY KEY,
    slug       VARCHAR(50)  NOT NULL,
    name       VARCHAR(255) NOT NULL,
    timezone   VARCHAR(64)  NOT NULL,
    status     VARCHAR(12)  NOT NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT now()
);
CREATE INDEX idx_organizations_ref_slug ON organizations_ref (slug);
