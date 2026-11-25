-- Course -> Group: a session (and the template that generates it) now belongs to a scheduled group, while
-- course_id stays denormalized so the attendance -> subscription stream is unchanged. group_id is a plain
-- reference (the group lives in course_db — no cross-database FK), added NOT NULL. Dev/demo data is
-- reseeded, so a transient DEFAULT 0 covers any pre-existing rows (which are wiped on reseed) before the
-- default is dropped, keeping the column NOT NULL for new rows without a destructive delete here.

ALTER TABLE sessions ADD COLUMN group_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE sessions ALTER COLUMN group_id DROP DEFAULT;
CREATE INDEX idx_sessions_org_group ON sessions (organization_id, group_id);

ALTER TABLE schedule_templates ADD COLUMN group_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE schedule_templates ALTER COLUMN group_id DROP DEFAULT;
CREATE INDEX idx_templates_org_group ON schedule_templates (organization_id, group_id);
