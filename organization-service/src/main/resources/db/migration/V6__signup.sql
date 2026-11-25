-- Phase 25 — Public Org Signup. A PENDING_VERIFICATION lifecycle state precedes the trial: an org
-- exists but is inert (no trial, no OrganizationCreated event) until its owner verifies their email.
-- Widen the status column (PENDING_VERIFICATION is 20 chars) and extend the check constraint.
ALTER TABLE organizations ALTER COLUMN status TYPE VARCHAR(24);
ALTER TABLE organizations DROP CONSTRAINT ck_organizations_status;
ALTER TABLE organizations ADD CONSTRAINT ck_organizations_status
    CHECK (status IN ('PENDING_VERIFICATION', 'TRIAL', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'ARCHIVED'));

-- Email-verification tokens: only the SHA-256 hash is stored (a leaked table is not a set of live
-- links), single-use (used_at), and expiring (expires_at). owner_user_id records the INACTIVE owner
-- provisioned in user-service, activated when the token is redeemed.
CREATE TABLE signup_verification_tokens (
    id              BIGSERIAL    PRIMARY KEY,
    organization_id BIGINT       NOT NULL,
    owner_user_id   BIGINT,
    owner_email     VARCHAR(255) NOT NULL,
    token_hash      VARCHAR(64)  NOT NULL,
    expires_at      TIMESTAMP    NOT NULL,
    used_at         TIMESTAMP,
    created_at      TIMESTAMP    NOT NULL,
    CONSTRAINT uq_signup_token_hash UNIQUE (token_hash)
);
CREATE INDEX idx_signup_token_org ON signup_verification_tokens (organization_id);
