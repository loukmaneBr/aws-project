-- Phase D: a MONTHLY plan is time-based — unlimited sessions within [start_date, end_date], expiring by
-- date only. Only a PACK carries a session count. Make total_sessions nullable and constrain PACK to
-- always have one (so a session-based plan can never lose its count).
ALTER TABLE subscriptions ALTER COLUMN total_sessions DROP NOT NULL;
ALTER TABLE subscriptions ADD CONSTRAINT ck_pack_has_sessions
    CHECK (type <> 'PACK' OR total_sessions IS NOT NULL);
