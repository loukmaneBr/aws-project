-- Phase 16. Delta reads for the enrollment stream (rosters and a student's own course list).
-- Application-managed timestamp; indexed by (organization_id, updated_at) for checkpoint queries.
ALTER TABLE enrollments ADD COLUMN updated_at TIMESTAMP;

UPDATE enrollments SET updated_at = COALESCE(enrolled_at, now()) WHERE updated_at IS NULL;

ALTER TABLE enrollments ALTER COLUMN updated_at SET NOT NULL;

CREATE INDEX idx_enrollments_sync ON enrollments (organization_id, updated_at);
