-- Phase 03 (expand). Add the tenant column to every identity table, NULLABLE for now so the
-- backfill (V4) can populate it before it becomes mandatory (V5). Split into three migrations so
-- each stage is independently reversible.
ALTER TABLE users               ADD COLUMN organization_id BIGINT;
ALTER TABLE student_profiles    ADD COLUMN organization_id BIGINT;
ALTER TABLE teacher_profiles    ADD COLUMN organization_id BIGINT;
ALTER TABLE parent_student_links ADD COLUMN organization_id BIGINT;
