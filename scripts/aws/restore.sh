#!/usr/bin/env bash
# Restores a backup taken by backup.sh into the in-cluster datastores (e.g. right after a fresh
# `terraform apply` + deploy at the start of a Learner Lab session), then verifies row counts match
# the ones recorded at backup time. Order: Postgres (kind/local only — on EKS it is RDS and is kept),
# Mongo, the Redis JWT revocation state (BEFORE the gateway takes traffic again, with the original
# absolute expiries), and the dead-letter queue (republished for operator replay; RESTORE_DLQ=0 skips).
#
#   RESTORE_CONFIRM=yes ./scripts/aws/restore.sh backups/20261126T101500Z
#   RESTORE_CONFIRM=yes ./scripts/aws/restore.sh s3://my-bucket/backups/20261126T101500Z   (AWS phase)
#
# DESTRUCTIVE: each database is replaced (pg_restore --clean). The backend Deployments are scaled to 0
# for the duration so live connections don't block the drop/recreate, and scaled back afterwards.
# The aulara_app role must already exist (the Postgres init ConfigMap creates it on a fresh cluster);
# ownership is restored, so Flyway history and RLS policies come back exactly as dumped.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

src="${1:-}"
[ -n "$src" ] || die "usage: RESTORE_CONFIRM=yes $0 <backup-dir | s3://bucket/backups/stamp>"
[ "${RESTORE_CONFIRM:-}" = "yes" ] || die "refusing to restore without RESTORE_CONFIRM=yes (this replaces the databases)"

if [[ "$src" == s3://* ]]; then
  dir="backups/restore-$(date -u +%Y%m%dT%H%M%SZ)"
  log "downloading $src -> $dir"
  aws s3 cp --recursive "$src" "$dir"
else
  dir="$src"
fi
[ -d "$dir" ] || die "backup dir $dir not found"
S3_BUCKET="" "$(dirname "$0")/verify-backup.sh" "$dir"   # never restore from a damaged backup
if ls "$dir"/*.dump >/dev/null 2>&1; then
  has_pod "$PG_POD" || die "backup has Postgres dumps but $PG_POD is absent (on EKS, Postgres is RDS: restore it with rds-lifecycle.sh)"
fi

# --- quiesce the app (remember replica counts) ---
declare -A replicas=()
for d in "${APP_DEPLOYMENTS[@]}"; do
  has_deploy "$d" || continue
  replicas[$d]=$(k get deploy "$d" -o jsonpath='{.spec.replicas}')
  k scale deploy "$d" --replicas=0 >/dev/null
done
log "scaled to 0: ${!replicas[*]}"
for d in "${!replicas[@]}"; do
  k wait --for=delete pod -l app="$d" --timeout=180s >/dev/null 2>&1 || true
done

restore_app() {
  for d in "${!replicas[@]}"; do
    k scale deploy "$d" --replicas="${replicas[$d]}" >/dev/null
  done
  log "scaled back up: ${!replicas[*]}"
}
trap restore_app EXIT   # always bring the app back, even if a restore step fails

# --- Postgres ---
for db in "${DBS[@]}"; do
  [ -s "$dir/$db.dump" ] || { log "no dump for $db — skipping"; continue; }
  log "pg_restore $db"
  k cp "$dir/$db.dump" "$PG_POD:/tmp/$db.dump" >/dev/null
  k exec "$PG_POD" -- pg_restore -U "$PG_SUPERUSER" -d "$db" --clean --if-exists --single-transaction "/tmp/$db.dump"
  k exec "$PG_POD" -- rm -f "/tmp/$db.dump"
done

# --- Mongo ---
if [ -s "$dir/notification_db.archive" ]; then
  if has_pod "$MONGO_POD"; then
    log "mongorestore notification_db"
    k cp "$dir/notification_db.archive" "$MONGO_POD:/tmp/notification_db.archive" >/dev/null
    k exec "$MONGO_POD" -- mongorestore --quiet --drop --archive=/tmp/notification_db.archive
    k exec "$MONGO_POD" -- rm -f /tmp/notification_db.archive
  else
    log "WARNING: backup has a Mongo archive but $MONGO_POD is absent — not restored"
  fi
fi

# --- Redis JWT revocation state (the gateway is still scaled to 0: no request is served before this) ---
if [ -f "$dir/redis-revocations.tsv" ]; then
  if has_pod "$REDIS_POD"; then
    "$(dirname "$0")/redis-state.sh" restore "$dir/redis-revocations.tsv"
  else
    die "backup has Redis revocation state but $REDIS_POD is absent — refusing to bring the gateway back without it"
  fi
fi

# --- RabbitMQ dead-letter queue ---
if [ -f "$dir/rabbitmq-dlq.json" ] && [ "${RESTORE_DLQ:-1}" = "1" ] && has_pod "$RABBIT_POD"; then
  if [ "$(rabbit_dlq_depth)" = "0" ]; then
    log "republishing exported DLQ messages to $DLX_NAME"
    with_rabbit_api py "$(dirname "$0")/rabbit_dlq.py" republish "$dir/rabbitmq-dlq.json" >&2
  else
    log "DLQ already holds messages — not republishing (avoid duplicates; RESTORE_DLQ=0 to silence)"
  fi
fi

# --- verify ---
if [ -f "$dir/counts.txt" ]; then
  now="$("$(dirname "$0")/verify-counts.sh")"
  if diff <(sort "$dir/counts.txt") <(echo "$now" | sort) >/dev/null; then
    log "VERIFIED: row counts match the backup"
    echo "$now" | sed 's/^/    /'
  else
    log "MISMATCH between backup counts and restored counts:"
    diff <(sort "$dir/counts.txt") <(echo "$now" | sort) || true
    exit 1
  fi
fi

trap - EXIT
restore_app
for d in "${!replicas[@]}"; do
  k rollout status deploy "$d" --timeout=300s >/dev/null && log "$d ready"
done
log "restore complete"
