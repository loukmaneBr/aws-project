-- Phase 03 (contract). Make tenancy mandatory and switch email uniqueness from global to per-org.
ALTER TABLE users               ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE student_profiles    ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE teacher_profiles    ALTER COLUMN organization_id SET NOT NULL;
ALTER TABLE parent_student_links ALTER COLUMN organization_id SET NOT NULL;

-- Email is unique PER ORGANIZATION now. Minors have NULL email (no login) and are excluded by the
-- partial predicate, so a tenant may hold any number of credential-less minors.
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_email_key;
CREATE UNIQUE INDEX uq_users_org_email ON users (organization_id, email) WHERE email IS NOT NULL;

-- Org-led composite indexes for the hot lookups (replace the single-column role/status indexes).
DROP INDEX IF EXISTS idx_users_role;
DROP INDEX IF EXISTS idx_users_status;
CREATE INDEX idx_users_org_role   ON users (organization_id, role);
CREATE INDEX idx_users_org_status ON users (organization_id, status);
CREATE INDEX idx_psl_org          ON parent_student_links (organization_id);
