-- Phase B (business-logic plan): a family's lesson plan now entitles a student to ONE course, so
-- attending a course draws only that course's pack — no cross-course drain, and a second course can
-- hold its own plan. Added nullable now (the add -> backfill -> enforce idiom used for tenancy): a
-- course-less legacy row is treated as course-agnostic during the transition and enforced NOT NULL in
-- a later migration once existing rows are backfilled.
ALTER TABLE subscriptions ADD COLUMN course_id BIGINT;

-- The hot path: the attendance consumer looks up a student's latest plan for the session's course.
CREATE INDEX idx_subscriptions_student_course
    ON subscriptions (organization_id, student_id, course_id, created_at DESC);
