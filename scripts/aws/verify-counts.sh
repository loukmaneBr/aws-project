#!/usr/bin/env bash
# Exact row-count sweep across every store, read inside the cluster. Run before a backup (it is stored
# with the backup as counts.txt) and after a restore, then compare — the Kubernetes counterpart of
# scripts/restore-verify.sh (same SQL). Counts as the Postgres superuser so RLS does not hide rows.
#   ./scripts/aws/verify-counts.sh
set -euo pipefail
source "$(dirname "$0")/lib.sh"

# Exact total live rows across all user tables (generic; no table list to maintain).
COUNT_SQL="SELECT COALESCE(sum((xpath('/row/cnt/text()', query_to_xml(format('SELECT count(*) AS cnt FROM %I.%I', schemaname, relname), false, true, '')))[1]::text::bigint), 0) FROM pg_stat_user_tables;"

# On EKS PostgreSQL is RDS (no pod): it is not part of the teardown — RDS snapshots protect it — and the
# app role could not count RLS-protected rows anyway, so only the in-cluster stores are counted.
if has_pod "$PG_POD"; then
  for db in "${DBS[@]}"; do
    rows=$(k exec "$PG_POD" -- psql -U "$PG_SUPERUSER" -d "$db" -tAqc "$COUNT_SQL" 2>/dev/null | tr -d '\r' || echo ERR)
    printf '%-17s %s\n' "$db" "${rows:-ERR}"
  done
fi

if has_pod "$MONGO_POD"; then
  docs=$(k exec "$MONGO_POD" -- mongosh --quiet notification_db --eval \
    'db.getCollectionNames().reduce((a,c)=>a+db.getCollection(c).countDocuments(),0)' 2>/dev/null | tr -d '\r' || echo ERR)
  printf '%-17s %s\n' "notification_db" "${docs:-ERR}"
fi
