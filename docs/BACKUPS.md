# Backups & restore (BUILD_PLAN_V3 Phase 28 — PR-C)

Retires the Phase-02 `pg_dump` stopgap. Targets: **RPO ≤ 15 min, RTO ≤ 4 h**, with a **rehearsed
restore** — the single most dangerous gap both councils flagged, now closed for real.

## What is backed up, and how

| Store | Mechanism | RPO |
|---|---|---|
| PostgreSQL (all 6 service DBs) | **managed-provider PITR** (continuous WAL) | ≤ 15 min |
| MongoDB (`notification_db`) | nightly `mongodump` (`scripts/backup.sh`) + offsite copy | ≤ 24 h |
| Redis | AOF append-only persistence (deploy overlay); state is rebuildable (JWT blacklist, rate-limit counters) — not separately backed up | n/a |
| RabbitMQ | persistent volume (deploy overlay); messages survive restart, and the transactional **outbox** is the durable source of truth for money/entitlement events | n/a |

Postgres holds the tenant data, so it gets the strong guarantee (PITR). Mongo holds notifications
(retention-bounded, Phase 26) — a nightly dump is proportionate. Redis and RabbitMQ hold rebuildable /
in-flight state; volumes keep them across restarts, and the outbox means no money event depends on the
broker surviving.

## Enabling managed-PG PITR

Turn on point-in-time recovery / continuous backup in the managed Postgres (provider-specific), set the
retention window to cover the RTO, and record the restore procedure. PITR gives "restore to any second
in the window", so the RPO is the WAL flush interval (≤ 15 min), not a nightly boundary.

## The restore rehearsal (RTO ≤ 4 h) — run once, then quarterly

The completion criterion: **staging rebuilt from backups alone matches pre-restore row counts.**

1. **Snapshot the counts** on current staging: `./scripts/restore-verify.sh > /tmp/before.txt`.
2. **Tear staging down** (simulate loss): stop the stack; note the target restore timestamp on the
   managed PG.
3. **Restore Postgres** via the provider's PITR to a fresh instance at that timestamp; point
   `POSTGRES_HOST` at it.
4. **Restore Mongo**:
   `docker exec -i aulara-mongodb-1 sh -c 'mongorestore --archive --drop' < <stamp>/notification_db.archive`.
5. **Bring the stack up** and **re-count**: `./scripts/restore-verify.sh > /tmp/after.txt`.
6. **Verify**: `diff /tmp/before.txt /tmp/after.txt` is empty (counts match) and `scripts/smoke.sh`
   passes. Record the wall-clock time — it must be ≤ 4 h. Attest the run (date, operator, elapsed,
   result) in the ops log.

## What replaced the stopgap

`scripts/backup-stopgap.sh` / `docs/BACKUP_STOPGAP.md` (nightly `pg_dump` of everything, RPO ≈ 24 h) are
**superseded**: Postgres is now continuous PITR (≤ 15 min), and the restore is a tested drill rather than
an untried dump. The stopgap script remains only as a dev-time convenience.
