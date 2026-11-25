-- Phase 16. Delta reads for the subscription stream (a family's plan and its remaining sessions).
-- Application-managed timestamp; indexed by (organization_id, updated_at) for checkpoint queries.
ALTER TABLE subscriptions ADD COLUMN updated_at TIMESTAMP;

UPDATE subscriptions SET updated_at = COALESCE(created_at, now()) WHERE updated_at IS NULL;

ALTER TABLE subscriptions ALTER COLUMN updated_at SET NOT NULL;

CREATE INDEX idx_subscriptions_sync ON subscriptions (organization_id, updated_at);
