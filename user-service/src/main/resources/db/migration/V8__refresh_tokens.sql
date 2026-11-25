-- Phase 14. Rotating refresh tokens with per-device families and reuse detection.
--
-- One row per issued refresh token. A "family" is one device/login: every refresh rotates the
-- current token (rotated_at set) and inserts its successor in the same family. Presenting a token
-- that was already rotated means it leaked — the whole family is revoked (stolen-token mitigation).
--
-- Only the SHA-256 hash is stored: a database leak yields no usable token.
CREATE TABLE refresh_tokens (
    id              BIGSERIAL    PRIMARY KEY,
    family_id       UUID         NOT NULL,
    token_hash      VARCHAR(64)  NOT NULL,
    user_id         BIGINT       NOT NULL,
    organization_id BIGINT       NOT NULL,
    issued_at       TIMESTAMP    NOT NULL DEFAULT now(),
    expires_at      TIMESTAMP    NOT NULL,
    rotated_at      TIMESTAMP,
    revoked         BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX idx_refresh_tokens_user    ON refresh_tokens (user_id);
CREATE INDEX idx_refresh_tokens_family  ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_expires ON refresh_tokens (expires_at);
