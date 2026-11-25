-- Phase 08. Tenant column on the payment ledger (expand -> backfill -> contract). Existing
-- single-center payments belong to organization #1.
ALTER TABLE payments ADD COLUMN organization_id BIGINT;
UPDATE payments SET organization_id = 1 WHERE organization_id IS NULL;
ALTER TABLE payments ALTER COLUMN organization_id SET NOT NULL;

CREATE INDEX idx_payments_org_student ON payments (organization_id, student_id);
CREATE INDEX idx_payments_org_paid_at ON payments (organization_id, paid_at);
