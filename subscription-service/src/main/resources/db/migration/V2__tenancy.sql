-- Phase 08. Tenant column on every subscription-owned table (expand -> backfill -> contract).
-- Existing single-center data belongs to organization #1.
ALTER TABLE subscriptions        ADD COLUMN organization_id BIGINT;
ALTER TABLE processed_attendance ADD COLUMN organization_id BIGINT;
ALTER TABLE renewal_requests     ADD COLUMN organization_id BIGINT;

UPDATE subscriptions        SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE processed_attendance SET organization_id = 1 WHERE organization_id IS NULL;
UPDATE renewal_requests     SET organization_id = 1 WHERE organization_id IS NULL;

ALTER TABLE subscriptions        ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE processed_attendance ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE renewal_requests     ALTER COLUMN organization_id SET NOT NULL;

CREATE INDEX idx_subscriptions_org_student ON subscriptions (organization_id, student_id);
CREATE INDEX idx_subscriptions_org_status  ON subscriptions (organization_id, status);
CREATE INDEX idx_renewal_requests_org      ON renewal_requests (organization_id);
