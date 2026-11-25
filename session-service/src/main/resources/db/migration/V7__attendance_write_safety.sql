-- Phase 13. Write-path safety for attendance.
-- occurred_at: the client's real mark time (offline-safe) beside marked_at (server record time).
ALTER TABLE attendance_records ADD COLUMN occurred_at TIMESTAMP;

-- Write idempotency for the attendance-submit endpoint: an Idempotency-Key claim keyed by
-- (organization_id, op_id). A duplicate submit (double-tap, offline replay) returns the finalized
-- view instead of re-finalizing or re-firing events. See aulara-common com.aulara.common.idempotency.*.
CREATE TABLE client_operations (
    organization_id BIGINT       NOT NULL,
    op_id           VARCHAR(64)  NOT NULL,
    endpoint        VARCHAR(120) NOT NULL,
    result_ref      TEXT,
    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_client_operations UNIQUE (organization_id, op_id)
);

CREATE INDEX idx_client_operations_created ON client_operations (created_at);
