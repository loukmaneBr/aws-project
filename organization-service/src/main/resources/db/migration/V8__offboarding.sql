-- Phase 26 — offboarding pipeline (dual-control). offboard_requested_at is set by the OWNER's
-- request; archived_at is stamped when the platform confirms the archive (ARCHIVED = instant lockout,
-- data intact). The purge job removes ARCHIVED orgs once archived_at is older than the retention window.
ALTER TABLE organizations ADD COLUMN offboard_requested_at TIMESTAMP;
ALTER TABLE organizations ADD COLUMN archived_at           TIMESTAMP;
CREATE INDEX idx_organizations_archived_at ON organizations (archived_at);
