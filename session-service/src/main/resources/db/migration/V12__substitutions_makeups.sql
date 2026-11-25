-- Phase 23. Teacher substitution and make-up linkage. Substitution swaps the effective teacher in and
-- preserves the original for audit; a make-up session links to the cancelled session it compensates.
-- The change-request table gains a proposed teacher for the SUBSTITUTION request type. Expand-only.

ALTER TABLE sessions ADD COLUMN substitute_teacher_id BIGINT;
ALTER TABLE sessions ADD COLUMN original_teacher_id   BIGINT;
ALTER TABLE sessions ADD COLUMN makeup_for_session_id BIGINT REFERENCES sessions (id);

ALTER TABLE session_change_requests ADD COLUMN proposed_teacher_id BIGINT;
