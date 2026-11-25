-- Phase 07 (backfill). Existing single-center data belongs to organization #1.
UPDATE sessions                SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE attendance_records      SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE session_change_requests SET organization_id = 1 WHERE organization_id IS NULL;
