-- Phase 13. Optimistic-lock column for @Version on enrollments: concurrent roster edits produce one
-- winner and one 409 instead of a lost update. Existing rows start at version 0.
ALTER TABLE enrollments ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
