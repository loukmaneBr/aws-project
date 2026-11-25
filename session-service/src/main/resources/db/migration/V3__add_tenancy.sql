-- Phase 07 (expand). Tenant column on every session-owned table, plus branch on sessions
-- (denormalized from the course), all nullable so the backfill (V4) can populate them first.
ALTER TABLE sessions                ADD COLUMN organization_id BIGINT;
ALTER TABLE sessions                ADD COLUMN branch_id       BIGINT;
ALTER TABLE attendance_records      ADD COLUMN organization_id BIGINT;
ALTER TABLE session_change_requests ADD COLUMN organization_id BIGINT;
