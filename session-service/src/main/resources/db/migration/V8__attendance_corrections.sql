-- Phase 15. Bounded, audited attendance corrections.
--
-- Append-only: a correction NEVER overwrites the original attendance_records row. The effective
-- status of a (session, student) is derived — the latest correction wins, or the original mark if
-- there is none — so the audit trail always shows what was first recorded and every change since.
--
-- correction_id is client-supplied (the op-id from Phase 13) and unique per organization: it is also
-- the AttendanceCorrected event id, so a replayed correction is deduped by the same mechanism that
-- dedupes broker redelivery.
CREATE TABLE attendance_corrections (
    id                   BIGSERIAL    PRIMARY KEY,
    correction_id        UUID         NOT NULL,
    organization_id      BIGINT       NOT NULL,
    session_id           BIGINT       NOT NULL,
    student_id           BIGINT       NOT NULL,
    old_status           VARCHAR(10),
    new_status           VARCHAR(10)  NOT NULL,
    reason               TEXT         NOT NULL,
    corrected_by_user_id BIGINT       NOT NULL,
    created_at           TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_attendance_corrections_id UNIQUE (organization_id, correction_id)
);

CREATE INDEX idx_attendance_corrections_session ON attendance_corrections (organization_id, session_id);
CREATE INDEX idx_attendance_corrections_student ON attendance_corrections (organization_id, student_id);
