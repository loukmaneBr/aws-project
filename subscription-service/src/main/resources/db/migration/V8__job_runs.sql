-- Phase 27 PR-C: scheduled-job visibility. One row per run — the queryable answer to "did the nightly
-- job run, and did it succeed?", and the backing record behind the job metrics and lateness alerts.
-- Written by the kernel JobRunRecorder; append-only by discipline (the app has no update/delete path).
CREATE TABLE job_runs (
    id          BIGSERIAL     PRIMARY KEY,
    job         VARCHAR(80)   NOT NULL,
    scope       VARCHAR(40)   NOT NULL DEFAULT 'ALL',
    started_at  TIMESTAMP     NOT NULL,
    finished_at TIMESTAMP     NOT NULL,
    outcome     VARCHAR(12)   NOT NULL,
    detail      VARCHAR(1000)
);

CREATE INDEX idx_job_runs_job_started ON job_runs (job, started_at DESC);
