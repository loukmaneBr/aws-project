-- Phase 06 (backfill). Existing single-center data belongs to organization #1 (the id
-- organization-service seeds by convention). Courses default to ACTIVE.
UPDATE courses     SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE courses     SET status = 'ACTIVE'   WHERE status IS NULL;
UPDATE enrollments SET organization_id = 1 WHERE organization_id IS NULL;
