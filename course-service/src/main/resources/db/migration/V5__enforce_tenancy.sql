-- Phase 06 (contract).
ALTER TABLE courses     ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE courses     ALTER COLUMN status          SET NOT NULL;
ALTER TABLE courses     ADD CONSTRAINT ck_courses_status CHECK (status IN ('ACTIVE', 'ARCHIVED'));
ALTER TABLE enrollments ALTER COLUMN organization_id SET NOT NULL;

-- ACTIVE-enrollment uniqueness now carries the org (course_id already implies the org, but this keeps
-- the constraint tenant-explicit for RLS later).
DROP INDEX IF EXISTS uq_enrollment_active;
CREATE UNIQUE INDEX uq_enrollment_active
    ON enrollments (organization_id, course_id, student_id) WHERE status = 'ACTIVE';

CREATE INDEX idx_courses_org_teacher ON courses (organization_id, teacher_id);
CREATE INDEX idx_courses_org_status  ON courses (organization_id, status);
CREATE INDEX idx_enrollments_org     ON enrollments (organization_id);
