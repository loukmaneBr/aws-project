-- Distributed lock for @Scheduled jobs (ShedLock, JdbcTemplateLockProvider). One row per job name; a pod
-- may run the job only while it holds the row (lock_until in the future). Lets the service run several
-- replicas without executing the same business job twice.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
