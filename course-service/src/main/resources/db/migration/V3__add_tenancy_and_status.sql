-- Phase 06 (expand). Tenant + branch columns and the course archival status, all nullable so the
-- backfill (V4) can populate them before they become mandatory (V5). branch_id stays nullable
-- forever (null = org-wide course).
ALTER TABLE courses     ADD COLUMN organization_id BIGINT;
ALTER TABLE courses     ADD COLUMN branch_id       BIGINT;
ALTER TABLE courses     ADD COLUMN status          VARCHAR(10);
ALTER TABLE enrollments ADD COLUMN organization_id BIGINT;
