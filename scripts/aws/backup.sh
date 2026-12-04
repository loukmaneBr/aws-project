#!/usr/bin/env bash
# Backs up every datastore that does NOT survive a session teardown, then verifies the backup.
#   - Postgres: pg_dump -Fc per service database as the superuser (in-cluster postgres-0: kind/local).
#               On EKS PostgreSQL is RDS and survives the teardown; RDS_SNAPSHOT=1 also takes a manual
#               RDS snapshot through rds-lifecycle.sh.
#   - Mongo (notification_db): mongodump archive, if the Mongo pod exists
#   - Redis: JWT revocation state with absolute expiries (redis-state.sh), if Redis runs
#   - RabbitMQ: dead-letter queue exported as JSON (messages stay in the queue), if RabbitMQ runs
#   - counts.txt: row/document counts at backup time (restore.sh compares against them)
#   - SHA256SUMS over every file; then verify-backup.sh checks the whole set (and the S3 copy)
# Files are written in the pod, then copied out with kubectl cp (no binary over exec stdout).
#
#   ./scripts/aws/backup.sh                              # -> backups/<UTC-stamp>/
#   S3_BUCKET=my-bucket ./scripts/aws/backup.sh          # + upload to s3://my-bucket/backups/<stamp>/ (AWS phase)
#
# Exits non-zero if ANY step or the verification fails — cleanup.sh relies on that to abort before deleting.
# Run from the repo root with a RELATIVE BACKUP_DIR (kubectl cp misreads Windows drive letters).
# The last line printed on stdout is the backup directory: dir=$(./scripts/aws/backup.sh | tail -1).
set -euo pipefail
source "$(dirname "$0")/lib.sh"

BACKUP_DIR="${BACKUP_DIR:-backups}"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
out="${BACKUP_DIR}/${stamp}"
umask 077
mkdir -p "$out"

log "counting rows (pre-backup snapshot)"
"$(dirname "$0")/verify-counts.sh" > "$out/counts.txt"

if has_pod "$PG_POD"; then
  for db in "${DBS[@]}"; do
    log "pg_dump $db"
    k exec "$PG_POD" -- pg_dump -U "$PG_SUPERUSER" -Fc -f "/tmp/$db.dump" "$db"
    k cp "$PG_POD:/tmp/$db.dump" "$out/$db.dump" >/dev/null
    k exec "$PG_POD" -- rm -f "/tmp/$db.dump"
    [ -s "$out/$db.dump" ] || die "empty dump for $db"
  done
else
  log "no $PG_POD pod — PostgreSQL is on RDS (kept across sessions; protected by RDS backups)"
  echo "postgres: RDS (not dumped; see rds-lifecycle.sh)" > "$out/postgres-on-rds.txt"
  if [ "${RDS_SNAPSHOT:-}" = "1" ]; then
    "$(dirname "$0")/rds-lifecycle.sh" snapshot "aulara-db-pre-teardown-$stamp"
  fi
fi

if has_pod "$MONGO_POD"; then
  log "mongodump notification_db"
  k exec "$MONGO_POD" -- mongodump --quiet --db=notification_db --archive=/tmp/notification_db.archive
  k cp "$MONGO_POD:/tmp/notification_db.archive" "$out/notification_db.archive" >/dev/null
  k exec "$MONGO_POD" -- rm -f /tmp/notification_db.archive
  [ -s "$out/notification_db.archive" ] || die "empty mongo archive"
else
  log "no $MONGO_POD pod — skipping Mongo"
fi

if has_pod "$REDIS_POD"; then
  "$(dirname "$0")/redis-state.sh" backup "$out/redis-revocations.tsv"
else
  log "no $REDIS_POD pod — skipping Redis revocation state"
fi

if has_pod "$RABBIT_POD"; then
  log "exporting the dead-letter queue ($DLQ_NAME)"
  with_rabbit_api py "$(dirname "$0")/rabbit_dlq.py" export "$out/rabbitmq-dlq.json" >&2 \
    || die "DLQ export failed or incomplete"
else
  log "no $RABBIT_POD pod — skipping the DLQ export"
fi

(cd "$out" && find . -type f ! -name SHA256SUMS | sed 's#^\./##' | LC_ALL=C sort | xargs sha256sum > SHA256SUMS)

if [ -n "${S3_BUCKET:-}" ]; then
  log "uploading to s3://${S3_BUCKET}/backups/${stamp}/ (server-side encrypted)"
  aws s3 cp --recursive --only-show-errors --sse AES256 "$out" "s3://${S3_BUCKET}/backups/${stamp}/"
fi

"$(dirname "$0")/verify-backup.sh" "$out"

# Written only now, after the verification: a backup whose verification failed was already uploaded above,
# and lab.sh up restores the latest backup that has this marker, never an unverified one.
if [ -n "${S3_BUCKET:-}" ]; then
  date -u +%Y-%m-%dT%H:%M:%SZ | aws s3 cp --only-show-errors --sse AES256 - "s3://${S3_BUCKET}/backups/${stamp}.verified"
fi

log "backup OK ($(du -sh "$out" | cut -f1)) — counts:"
sed 's/^/    /' "$out/counts.txt" >&2
echo "$out"
