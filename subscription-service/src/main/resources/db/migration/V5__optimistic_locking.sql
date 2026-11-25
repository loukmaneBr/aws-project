-- Phase 13. Optimistic-lock column for @Version on subscriptions: a concurrent edit that raced and
-- lost is rejected (409) instead of silently overwriting. Existing rows start at version 0.
ALTER TABLE subscriptions ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
