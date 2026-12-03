#!/usr/bin/env bash
# BUILD_PLAN_V3 Phase 28 restore-rehearsal verification: an EXACT row-count sweep across every store, so
# a restore can be proven to "match pre-restore counts". Run it just before the drill (snapshot the
# numbers) and again after the restore, then diff. Reads managed Postgres via psql and Mongo via the
# container.
#   PGHOST=... PGUSER=... PGPASSWORD=... MONGO_CONTAINER=aulara-mongodb-1 ./scripts/restore-verify.sh
set -euo pipefail

PGHOST="${PGHOST:-${POSTGRES_HOST:-localhost}}"
PGPORT="${PGPORT:-${POSTGRES_PORT:-5432}}"
PGUSER="${PGUSER:-${POSTGRES_USER:-aulara}}"
MONGO_CONTAINER="${MONGO_CONTAINER:-aulara-mongodb-1}"
export PGPASSWORD="${PGPASSWORD:-${POSTGRES_PASSWORD:-}}"

# Exact total live rows across all user tables in a database (generic; no table list to maintain).
COUNT_SQL="SELECT COALESCE(sum((xpath('/row/cnt/text()', \
  query_to_xml(format('SELECT count(*) AS cnt FROM %I.%I', schemaname, relname), false, true, '')))[1]::text::bigint), 0) \
  FROM pg_stat_user_tables;"

echo "# store            rows"
for db in organization_db user_db course_db session_db subscription_db payment_db; do
  rows=$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$db" -tAqc "$COUNT_SQL" 2>/dev/null || echo ERR)
  printf '%-17s %s\n' "$db" "$rows"
done

mongo_docs=$(docker exec "$MONGO_CONTAINER" mongosh --quiet notification_db --eval \
  'db.getCollectionNames().reduce((a,c)=>a+db.getCollection(c).countDocuments(),0)' 2>/dev/null || echo ERR)
printf '%-17s %s\n' "notification_db" "$mongo_docs"
