-- Phase 25 — self-service password recovery (R1-A). Only the SHA-256 hash of each reset token is
-- stored (a leaked table is not a set of live reset links); tokens are single-use (used_at) and
-- expiring (expires_at). A successful reset also revokes every refresh family for the user.
CREATE TABLE password_reset_tokens (
    id              BIGSERIAL   PRIMARY KEY,
    user_id         BIGINT      NOT NULL,
    organization_id BIGINT      NOT NULL,
    token_hash      VARCHAR(64) NOT NULL,
    expires_at      TIMESTAMP   NOT NULL,
    used_at         TIMESTAMP,
    created_at      TIMESTAMP   NOT NULL,
    CONSTRAINT uq_password_reset_hash UNIQUE (token_hash)
);
CREATE INDEX idx_password_reset_user ON password_reset_tokens (user_id);
