-- M9: refcount the usage mirror. Before V12 a student had one enrollment per course; since the
-- Course -> Group split a student can hold ACTIVE enrollments in several groups of the SAME course,
-- which collapse to one (organization_id, student_id, course_id) mirror row. Without a count, ending
-- one group deletes that row and drops the student from the usage counter even though a sibling group
-- keeps them active. Count the backing enrollments so the row (and the student's usage) is removed only
-- when the LAST group-enrollment for that course ends. Existing rows back >= 1 active enrollment -> 1.
ALTER TABLE org_active_enrollments ADD COLUMN active_count INT NOT NULL DEFAULT 1;
