-- L11 (docs/BACKEND_REVIEW.md): payment-service judged "today" (charge overdue/aging, a payment's
-- not-in-the-future rule, the receipt-number year) in the SERVER zone, so for an org whose timezone
-- differs from the host a charge could read overdue — or a payment be rejected as future-dated — a
-- calendar day early or late. Same fix as H3 in subscription-/course-/session-service: derive "today"
-- in each org's own zone from a local tenant read-model fed by organization.* events.
--
-- Cross-tenant reference keyed by the org id itself (no organization_id column), so it is deliberately
-- OUTSIDE Row-Level Security — like the other *_ref / infra tables — and the registry consumer writes
-- it with no tenant in context.
CREATE TABLE organizations_ref (
    id         BIGINT       PRIMARY KEY,
    slug       VARCHAR(50)  NOT NULL,
    name       VARCHAR(255) NOT NULL,
    timezone   VARCHAR(64)  NOT NULL,
    status     VARCHAR(12)  NOT NULL,
    updated_at TIMESTAMP    NOT NULL DEFAULT now()
);
CREATE INDEX idx_organizations_ref_slug ON organizations_ref (slug);
