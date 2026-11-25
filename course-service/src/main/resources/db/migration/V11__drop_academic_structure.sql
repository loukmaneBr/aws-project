-- Remove the academic-structure layer (Levels, Subjects, Classes and their dependents). Aulara is a
-- tutoring/language-center platform: courses stand alone and the Course -> Group model replaces classes.
-- Dropped child -> parent so no FK is left dangling. Dropping a table also drops its RLS policies and indexes.

DROP TABLE IF EXISTS class_enrollments;
DROP TABLE IF EXISTS class_subjects;
DROP TABLE IF EXISTS teacher_subjects;
DROP TABLE IF EXISTS school_classes;
DROP TABLE IF EXISTS terms;
DROP TABLE IF EXISTS academic_years;
DROP TABLE IF EXISTS subjects;
DROP TABLE IF EXISTS levels;

-- Teacher, capacity and (free-text) level move off the course: the course is now just the sellable
-- program. They live on the group from V12 onward. Dropping teacher_id also drops idx_courses_teacher_id.
ALTER TABLE courses DROP COLUMN IF EXISTS teacher_id;
ALTER TABLE courses DROP COLUMN IF EXISTS capacity;
ALTER TABLE courses DROP COLUMN IF EXISTS level;
