-- Phase 07 (contract).
ALTER TABLE sessions                ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE attendance_records      ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE session_change_requests ALTER COLUMN organization_id SET NOT NULL;

-- Org-led indexes replace the single-column session indexes; "today/upcoming/past" scans lead with
-- the org (idx_sessions_org_start).
DROP INDEX IF EXISTS idx_sessions_start_time;
DROP INDEX IF EXISTS idx_sessions_teacher;
DROP INDEX IF EXISTS idx_sessions_status;
CREATE INDEX idx_sessions_org_start   ON sessions (organization_id, start_time);
CREATE INDEX idx_sessions_org_teacher ON sessions (organization_id, teacher_id);
CREATE INDEX idx_sessions_org_status  ON sessions (organization_id, status);
CREATE INDEX idx_attendance_org       ON attendance_records (organization_id);
CREATE INDEX idx_change_requests_org  ON session_change_requests (organization_id);
