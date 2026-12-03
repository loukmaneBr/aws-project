#!/usr/bin/env bash
# Verifies a backup directory written by backup.sh BEFORE anything is deleted. Exits non-zero on any doubt.
#   - SHA256SUMS: every file intact
#   - Postgres dumps (kind/local): readable custom-format archives (pg_restore --list, inside postgres-0)
#   - Mongo archive: parseable (mongorestore --dryRun, inside the Mongo pod)
#   - Redis revocation file: header + well-formed "key<TAB>expiry<TAB>value" lines
#   - DLQ export: valid JSON holding as many messages as the queue had
#   - S3 copy (if S3_BUCKET is set): same files, same sizes
#
#   ./scripts/aws/verify-backup.sh backups/20261130T120000Z
set -euo pipefail
source "$(dirname "$0")/lib.sh"

dir="${1:-}"
[ -d "$dir" ] || die "usage: $0 <backup-dir>"
fail() { printf 'BACKUP VERIFICATION FAILED: %s\n' "$*" >&2; exit 1; }

[ -s "$dir/SHA256SUMS" ] || fail "no SHA256SUMS in $dir"
(cd "$dir" && sha256sum --quiet -c SHA256SUMS) || fail "checksum mismatch"
[ -s "$dir/counts.txt" ] || [ -f "$dir/postgres-on-rds.txt" ] || fail "no counts.txt"

for db in "${DBS[@]}"; do
  [ -f "$dir/$db.dump" ] || continue
  has_pod "$PG_POD" || fail "cannot validate $db.dump without $PG_POD"
  # Full read of the archive (not just its table of contents): a truncated dump fails here.
  k exec -i "$PG_POD" -- pg_restore -f /dev/null < "$dir/$db.dump" || fail "$db.dump is not a complete archive"
done
if has_pod "$PG_POD" && [ ! -f "$dir/postgres-on-rds.txt" ]; then
  for db in "${DBS[@]}"; do [ -s "$dir/$db.dump" ] || fail "missing dump for $db"; done
fi

if [ -f "$dir/notification_db.archive" ]; then
  if has_pod "$MONGO_POD"; then
    # Real test restore into a scratch database, then compare the document count with counts.txt.
    tmpdb=aulara_backup_verify
    k exec -i "$MONGO_POD" -- mongorestore --quiet --drop --archive \
      --nsFrom='notification_db.*' --nsTo="$tmpdb.*" < "$dir/notification_db.archive" \
      || fail "notification_db.archive could not be restored"
    got=$(k exec "$MONGO_POD" -- mongosh --quiet "$tmpdb" --eval \
      'db.getCollectionNames().reduce((a,c)=>a+db.getCollection(c).countDocuments(),0)' | tr -d '\r')
    k exec "$MONGO_POD" -- mongosh --quiet "$tmpdb" --eval 'db.dropDatabase()' >/dev/null
    want=$(awk '$1=="notification_db"{print $2}' "$dir/counts.txt")
    [ -z "$want" ] || [ "$got" = "$want" ] || fail "Mongo archive holds $got documents, expected $want"
  fi
elif has_pod "$MONGO_POD"; then
  fail "Mongo runs but the backup has no notification_db.archive"
fi

if [ -f "$dir/redis-revocations.tsv" ]; then
  head -1 "$dir/redis-revocations.tsv" | grep -q '^# aulara redis revocation state' || fail "redis file has no header"
  # awk alone (no `grep -v '^#'`): with zero keys grep exits 1, which pipefail turns into a silent exit.
  bad=$(awk -F'\t' '!/^#/ && (NF != 3 || $2 !~ /^-?[0-9]+$/)' "$dir/redis-revocations.tsv" | wc -l)
  [ "$bad" -eq 0 ] || fail "$bad malformed lines in redis-revocations.tsv"
elif has_pod "$REDIS_POD"; then
  fail "Redis runs but the backup has no redis-revocations.tsv"
fi

if [ -f "$dir/rabbitmq-dlq.json" ]; then
  py - "$dir/rabbitmq-dlq.json" <<'PY' || fail "DLQ export is not complete JSON"
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
assert len(d["messages"]) >= d["depth_at_export"], "fewer messages than the queue held"
PY
elif has_pod "$RABBIT_POD"; then
  fail "RabbitMQ runs but the backup has no rabbitmq-dlq.json"
fi

if [ -n "${S3_BUCKET:-}" ]; then
  stamp=$(basename "$dir")
  # "size path" for every object / file, compared as sorted sets.
  remote=$(aws s3 ls --recursive "s3://${S3_BUCKET}/backups/${stamp}/" | awk '{print $3, $4}' \
    | sed "s# backups/${stamp}/# #" | LC_ALL=C sort)
  here=$(cd "$dir" && find . -type f | sed 's#^\./##' | while read -r f; do echo "$(wc -c < "$f" | tr -d ' ') $f"; done | LC_ALL=C sort)
  [ "$remote" = "$here" ] || fail "S3 copy differs from the local backup"
fi

log "backup VERIFIED: $dir ($(find "$dir" -type f | wc -l | tr -d ' ') files)"
