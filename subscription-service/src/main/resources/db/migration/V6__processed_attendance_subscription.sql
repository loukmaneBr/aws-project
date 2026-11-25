-- Phase 15. Record WHICH subscription a PRESENT attendance was deducted from.
--
-- A correction refunds the session to the pack it was actually taken from. Without this link the
-- refund would land on "the student's current plan", which is the wrong pack whenever the student
-- renewed between the original mark and the correction — real money in the wrong place.
--
-- Nullable: rows written before this migration have no link, and the consumer falls back to the
-- student's latest plan for them (the pre-Phase-15 behaviour) rather than refusing the correction.
ALTER TABLE processed_attendance ADD COLUMN subscription_id BIGINT;

CREATE INDEX idx_processed_attendance_lookup
    ON processed_attendance (organization_id, session_id, student_id);
