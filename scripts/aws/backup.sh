#!/usr/bin/env bash
# Backs up every in-cluster datastore BEFORE a session teardown (FinOps: compute is destroyed each
# Learner Lab session; data survives through these backups).
#   - Postgres: pg_dump -Fc per service database, taken as the superuser (RLS must not filter rows)
#   - Mongo (notification_db): mongodump archive, if the Mongo pod exists
#   - counts.txt: exact row counts at backup time (restore.sh verifies against them)
# Files are written in the pod, then copied out with kubectl cp (no binary over exec stdout).
#
#   ./scripts/aws/backup.sh                              # -> backups/<UTC-stamp>/
#   S3_BUCKET=my-bucket ./scripts/aws/backup.sh          # + upload to s3://my-bucket/backups/<stamp>/ (AWS phase)
#
# Run from the repo root with a RELATIVE BACKUP_DIR (kubectl cp misreads Windows drive letters).
# The last line printed is the backup directory, so it can be captured: dir=$(... | tail -1).
set -euo pipefail
source "$(dirname "$0")/lib.sh"

BACKUP_DIR="${BACKUP_DIR:-backups}"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
out="${BACKUP_DIR}/${stamp}"
mkdir -p "$out"

has_pod "$PG_POD" || die "Postgres pod $PG_POD not found in namespace $NS"

log "counting rows (pre-backup snapshot)"
"$(dirname "$0")/verify-counts.sh" > "$out/counts.txt"

for db in "${DBS[@]}"; do
  log "pg_dump $db"
  k exec "$PG_POD" -- pg_dump -U "$PG_SUPERUSER" -Fc -f "/tmp/$db.dump" "$db"
  k cp "$PG_POD:/tmp/$db.dump" "$out/$db.dump" >/dev/null
  k exec "$PG_POD" -- rm -f "/tmp/$db.dump"
  [ -s "$out/$db.dump" ] || die "empty dump for $db"
done

if has_pod "$MONGO_POD"; then
  log "mongodump notification_db"
  k exec "$MONGO_POD" -- mongodump --quiet --db=notification_db --archive=/tmp/notification_db.archive
  k cp "$MONGO_POD:/tmp/notification_db.archive" "$out/notification_db.archive" >/dev/null
  k exec "$MONGO_POD" -- rm -f /tmp/notification_db.archive
  [ -s "$out/notification_db.archive" ] || die "empty mongo archive"
else
  log "no $MONGO_POD pod — skipping Mongo"
fi

if [ -n "${S3_BUCKET:-}" ]; then
  log "uploading to s3://${S3_BUCKET}/backups/${stamp}/"
  aws s3 cp --recursive "$out" "s3://${S3_BUCKET}/backups/${stamp}/"
fi

log "backup OK ($(du -sh "$out" | cut -f1)) — counts:"
sed 's/^/    /' "$out/counts.txt"
echo "$out"
