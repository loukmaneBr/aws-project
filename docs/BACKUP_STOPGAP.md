# Backup stopgap (interim)

> **Status: SUPERSEDED (BUILD_PLAN_V3 Phase 28).** Postgres is now on managed point-in-time recovery (RPO ≤ 15 min) with a rehearsed restore — see **[BACKUPS.md](BACKUPS.md)**. This Phase-02 `pg_dump` posture (RPO ≈ 24 h, untested restore) remains only as a dev-time convenience.

## What it does

[`scripts/backup-stopgap.sh`](../scripts/backup-stopgap.sh) dumps, to a timestamped directory:

- every service Postgres database (`pg_dump -Fc`): `organization_db`, `user_db`, `course_db`, `session_db`, `subscription_db`, `payment_db`;
- the notification store (`mongodump --archive`): `notification_db`;

then, if `OFFSITE_DEST` is set, copies the directory offsite, and prunes local dumps older than `RETENTION_DAYS` (default 14).

## Run it

Manual (one-off, from the repo root on the Docker host):

```bash
BACKUP_DIR=./backups OFFSITE_DEST=user@backup-host:/srv/aulara-backups ./scripts/backup-stopgap.sh
```

Nightly via cron on the Docker host:

```bash
30 2 * * *  cd /path/to/aulara && OFFSITE_DEST=user@backup-host:/srv/aulara-backups ./scripts/backup-stopgap.sh >> /var/log/aulara-backup.log 2>&1
```

Container names default to compose's `aulara-postgres-1` / `aulara-mongodb-1`; override with `POSTGRES_CONTAINER` / `MONGO_CONTAINER` if your project name differs (`docker ps --format '{{.Names}}'` to check).

## Restore (spot check)

Postgres (into a running container):

```bash
docker exec -i aulara-postgres-1 pg_restore -U aulara -d organization_db --clean < backups/<stamp>/organization_db.dump
```

Mongo:

```bash
docker exec -i aulara-mongodb-1 sh -c 'mongorestore --archive --drop' < backups/<stamp>/notification_db.archive
```

## Limitations (why this is only a stopgap)

- Crash-consistent per-dump, **not** point-in-time — data written between nightly runs is lost on host failure (RPO ≈ 24 h, versus the ≤ 15 min target).
- No automated restore rehearsal — Phase 28 makes restore a tested, scheduled drill.
- Offsite copy is best-effort (`rsync` then `scp` fallback).
