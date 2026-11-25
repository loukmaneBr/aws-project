-- Phase 16. Delta reads: every daily-loop stream carries a server-clock updated_at, indexed by
-- (organization_id, updated_at) so `updatedAfter` checkpoint queries are index-served.
--
-- Timestamps are application-managed (@PrePersist/@PreUpdate), not trigger-managed: there is exactly
-- one write path per row, and keeping the rule in the entity means it is visible to anyone reading
-- the code rather than hidden in the schema.
--
-- Backfill uses each row's best-known time so existing rows sort sensibly against new ones instead of
-- all colliding at the migration instant.
ALTER TABLE attendance_records     ADD COLUMN updated_at TIMESTAMP;
ALTER TABLE attendance_corrections ADD COLUMN updated_at TIMESTAMP;

UPDATE attendance_records     SET updated_at = COALESCE(marked_at, now()) WHERE updated_at IS NULL;
UPDATE attendance_corrections SET updated_at = created_at                 WHERE updated_at IS NULL;

ALTER TABLE attendance_records     ALTER COLUMN updated_at SET NOT NULL;
ALTER TABLE attendance_corrections ALTER COLUMN updated_at SET NOT NULL;

CREATE INDEX idx_attendance_records_sync     ON attendance_records (organization_id, updated_at);
CREATE INDEX idx_attendance_corrections_sync ON attendance_corrections (organization_id, updated_at);
-- sessions already carry updated_at (V1); this is the index the delta query needs.
CREATE INDEX idx_sessions_sync               ON sessions (organization_id, updated_at);
