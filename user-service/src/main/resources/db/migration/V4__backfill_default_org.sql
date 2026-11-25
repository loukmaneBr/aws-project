-- Phase 03 (backfill). All pre-existing single-center data belongs to organization #1 — the id that
-- organization-service seeds by convention (see its V2__seed_default_organization). On a fresh
-- database this touches zero rows: the bootstrap admin is created at startup already carrying its
-- organization id.
UPDATE users               SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE student_profiles    SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE teacher_profiles    SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE parent_student_links SET organization_id = 1 WHERE organization_id IS NULL;
