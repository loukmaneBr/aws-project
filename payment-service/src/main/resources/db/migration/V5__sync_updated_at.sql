-- Phase 16. Delta reads for the payment stream.
--
-- Payments are append-only in practice, so updated_at equals created_at for existing rows; the column
-- exists so every sync stream answers `updatedAfter` with identical semantics rather than the client
-- having to special-case one of them.
ALTER TABLE payments ADD COLUMN updated_at TIMESTAMP;

UPDATE payments SET updated_at = COALESCE(created_at, now()) WHERE updated_at IS NULL;

ALTER TABLE payments ALTER COLUMN updated_at SET NOT NULL;

CREATE INDEX idx_payments_sync ON payments (organization_id, updated_at);
