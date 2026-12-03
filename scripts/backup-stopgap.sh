#!/usr/bin/env bash
# ============================================================================
# Aulara interim backup stopgap (BUILD_PLAN_V3 Phase 02).
#
# TEMPORARY: replaced by managed-Postgres PITR + a rehearsed restore in Phase 28.
# Until then, this dumps every service database (Postgres) and the notification
# store (Mongo) to a timestamped directory and, if configured, copies it offsite.
#
# Intended to run from cron on the Docker host, e.g. nightly at 02:30:
#   30 2 * * *  /path/to/aulara/scripts/backup-stopgap.sh >> /var/log/aulara-backup.log 2>&1
#
# Env:
#   BACKUP_DIR            local output root (default: ./backups)
#   POSTGRES_CONTAINER    compose postgres container name (default: aulara-postgres-1)
#   MONGO_CONTAINER       compose mongo container name    (default: aulara-mongodb-1)
#   POSTGRES_USER         (default: aulara)
#   OFFSITE_DEST          optional rsync/scp destination; if set, the dump dir is copied there
#   RETENTION_DAYS        prune local dumps older than this (default: 14)
# ============================================================================
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-./backups}"
POSTGRES_CONTAINER="${POSTGRES_CONTAINER:-aulara-postgres-1}"
MONGO_CONTAINER="${MONGO_CONTAINER:-aulara-mongodb-1}"
POSTGRES_USER="${POSTGRES_USER:-aulara}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"

DBS=(organization_db user_db course_db session_db subscription_db payment_db)
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="${BACKUP_DIR}/${STAMP}"
mkdir -p "${OUT}"

echo "[backup] $(date -Is) -> ${OUT}"

for db in "${DBS[@]}"; do
  echo "[backup] pg_dump ${db}"
  docker exec "${POSTGRES_CONTAINER}" pg_dump -U "${POSTGRES_USER}" -Fc "${db}" > "${OUT}/${db}.dump"
done

echo "[backup] mongodump notification_db"
docker exec "${MONGO_CONTAINER}" sh -c 'mongodump --db=notification_db --archive' > "${OUT}/notification_db.archive"

echo "[backup] wrote $(du -sh "${OUT}" | cut -f1)"

if [[ -n "${OFFSITE_DEST:-}" ]]; then
  echo "[backup] copying offsite -> ${OFFSITE_DEST}"
  rsync -a "${OUT}" "${OFFSITE_DEST}/" || scp -r "${OUT}" "${OFFSITE_DEST}/"
fi

# Prune old local dumps.
find "${BACKUP_DIR}" -maxdepth 1 -type d -name '20*' -mtime "+${RETENTION_DAYS}" -exec rm -rf {} + 2>/dev/null || true
echo "[backup] done"
