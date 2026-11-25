#!/usr/bin/env bash
# BUILD_PLAN_V3 Phase 28 real backups — the MongoDB half. PostgreSQL is covered by the managed
# provider's point-in-time recovery (see docs/BACKUPS.md), so this dumps only the containerized
# notification store, copies it offsite, and prunes old local dumps. Run nightly on the VM via cron:
#   30 2 * * *  cd /opt/aulara && BACKUP_DIR=/srv/aulara-backups OFFSITE_DEST=user@host:/srv/aulara-offsite \
#                 ./scripts/backup.sh >> /var/log/aulara-backup.log 2>&1
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-./backups}"
MONGO_CONTAINER="${MONGO_CONTAINER:-aulara-mongodb-1}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
dest="${BACKUP_DIR}/${stamp}"
mkdir -p "${dest}"

echo "==> mongodump notification_db -> ${dest}/notification_db.archive"
docker exec "${MONGO_CONTAINER}" sh -c 'mongodump --quiet --archive --db=notification_db' \
  > "${dest}/notification_db.archive"
[ -s "${dest}/notification_db.archive" ] || { echo "FATAL: empty mongo archive" >&2; exit 1; }

if [ -n "${OFFSITE_DEST:-}" ]; then
  echo "==> copying offsite -> ${OFFSITE_DEST}/${stamp}"
  rsync -a "${dest}/" "${OFFSITE_DEST}/${stamp}/" || scp -r "${dest}" "${OFFSITE_DEST}/"
fi

echo "==> pruning local dumps older than ${RETENTION_DAYS} days"
find "${BACKUP_DIR}" -maxdepth 1 -type d -name '20*' -mtime "+${RETENTION_DAYS}" -exec rm -rf {} + 2>/dev/null || true

echo "==> backup OK: ${dest}"
