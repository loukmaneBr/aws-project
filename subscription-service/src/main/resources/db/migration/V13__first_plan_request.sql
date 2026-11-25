-- First-plan request: a family may ask for a plan on a course they hold no subscription for yet.
-- The renewal_requests queue now carries BOTH kinds of ask: a RENEWAL points at an existing
-- subscription (as before); a FIRST_PLAN names the target (student, course) and the admin fills in
-- the plan details at approval. subscription_id therefore becomes nullable, and a CHECK keeps every
-- row well-formed as exactly one of the two shapes. Existing rows all carry a subscription_id, so
-- they satisfy the CHECK unchanged.
ALTER TABLE renewal_requests ALTER COLUMN subscription_id DROP NOT NULL;
ALTER TABLE renewal_requests ADD COLUMN student_id BIGINT;
ALTER TABLE renewal_requests ADD COLUMN course_id  BIGINT;

ALTER TABLE renewal_requests ADD CONSTRAINT ck_renewal_request_kind CHECK (
    subscription_id IS NOT NULL
    OR (student_id IS NOT NULL AND course_id IS NOT NULL)
);

-- Serves the "one pending first-plan ask per (student, course)" guard.
CREATE INDEX idx_renewal_requests_org_course_student
    ON renewal_requests (organization_id, course_id, student_id);
