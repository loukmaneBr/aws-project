#!/usr/bin/env bash
# Shared helpers for the Kubernetes (kind / EKS) persistence scripts. Sourced, not executed.
#
# Env (all optional):
#   NAMESPACE     app namespace              (default: aulara)
#   KUBE_CONTEXT  kubectl context            (default: current context)
#   PG_POD        Postgres StatefulSet pod   (default: postgres-0). Absent on EKS: PostgreSQL is RDS and
#                 SQL helpers run psql in a throwaway pod with the app's own connection settings.
#   PG_SUPERUSER  dump/restore as superuser  (default: aulara) — NOT the app role: aulara_app is
#                 subject to RLS FORCE, so a dump taken as it would silently miss tenant rows.
#   PGSSLMODE     sslmode for the throwaway psql pod (default: require — RDS enforces TLS)
#   MONGO_POD     Mongo StatefulSet pod      (default: mongodb-0; skipped if absent)
#   REDIS_POD     a Redis pod to exec into   (default: redis-0)
#   RABBIT_POD    a RabbitMQ pod to exec into (default: rabbitmq-0)

# Git-Bash on Windows rewrites POSIX-looking args (e.g. the in-pod path /tmp/x.dump) into Windows paths
# before calling native programs like kubectl.exe. Disable that; it is a no-op on Linux/macOS.
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'

NS="${NAMESPACE:-aulara}"
PG_POD="${PG_POD:-postgres-0}"
PG_SUPERUSER="${PG_SUPERUSER:-aulara}"
MONGO_POD="${MONGO_POD:-mongodb-0}"
REDIS_POD="${REDIS_POD:-redis-0}"
RABBIT_POD="${RABBIT_POD:-rabbitmq-0}"

# One database per service (database-per-service) — same list as scripts/backup-stopgap.sh.
DBS=(organization_db user_db course_db session_db subscription_db payment_db)

# Databases that hold a transactional outbox (outbox_events) — drained before a teardown.
OUTBOX_DBS=(organization_db payment_db subscription_db)

# ShedLock job names per database (the @SchedulerLock names). Holding these rows stops every replica
# from starting the job — that is how a teardown pauses the scheduled event producers.
declare -A JOB_LOCKS=(
  [organization_db]="organization.dunning organization.never-activated-purge organization.offboarding-purge organization.renewal-invoice organization.trial-expiry organization.trial-reminder organization.usage-reconciliation"
  [session_db]="session.generation"
  [subscription_db]="subscription.recompute"
)
FREEZE_OWNER="aulara-maintenance-freeze"

# Backend Deployments that hold DB connections (scaled to 0 during a restore). Missing ones are skipped.
APP_DEPLOYMENTS=(api-gateway organization-service user-service course-service session-service
                 subscription-service payment-service notification-service)

DLQ_NAME="tutoring.events.dlq"
DLX_NAME="tutoring.events.dlx"

k() { kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} -n "$NS" "$@"; }
kk() { kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} "$@"; }   # cluster-wide / other namespaces
log() { printf '[%s] %s\n' "$(date -u +%H:%M:%S)" "$*" >&2; }
die() { printf 'FATAL: %s\n' "$*" >&2; exit 1; }
has_pod() { k get pod "$1" >/dev/null 2>&1; }
has_deploy() { k get deploy "$1" >/dev/null 2>&1; }
py() { if command -v python3 >/dev/null 2>&1 && python3 -c 'pass' 2>/dev/null; then python3 "$@"; else python "$@"; fi; }

# Name of the (hash-suffixed) ConfigMap / Secret the app pods load: $1 = configMapRef | secretRef.
app_ref() {
  k get deploy user-service -o jsonpath="{.spec.template.spec.containers[0].envFrom[?(@.$1)].$1.name}" 2>/dev/null
}
app_secret_value() {  # $1 = key in the app Secret (decoded to stdout)
  local sec; sec=$(app_ref secretRef); [ -n "$sec" ] || return 1
  k get secret "$sec" -o jsonpath="{.data.$1}" | base64 -d
}
app_config_value() {  # $1 = key in the app ConfigMap
  local cm; cm=$(app_ref configMapRef); [ -n "$cm" ] || return 1
  k get configmap "$cm" -o jsonpath="{.data.$1}"
}

# Run SQL ($2) against database $1; prints unaligned, tuples-only rows.
#   kind/local: psql inside the postgres-0 pod as the superuser.
#   EKS (no postgres pod — the DB is RDS): psql in a throwaway pod that loads the app's own ConfigMap and
#   Secret (role aulara_app; the outbox and shedlock tables it touches are owned by it, not under RLS).
pg_sql() {
  local db="$1" sql="$2"
  if has_pod "$PG_POD"; then
    printf '%s\n' "$sql" | k exec -i "$PG_POD" -- psql -U "$PG_SUPERUSER" -d "$db" -X -tAq -v ON_ERROR_STOP=1 | tr -d '\r'
    return "${PIPESTATUS[1]}"
  fi
  local cm sec name image="${PSQL_IMAGE:-postgres:17-alpine}"
  cm=$(app_ref configMapRef); sec=$(app_ref secretRef)
  [ -n "$cm" ] && [ -n "$sec" ] || die "cannot find the app ConfigMap/Secret (is user-service deployed?)"
  name="psql-$(date +%s)-$RANDOM"
  local overrides
  overrides=$(cat <<JSON
{"spec":{"restartPolicy":"Never","containers":[{"name":"$name","image":"$image","stdin":true,"stdinOnce":true,
"command":["sh","-c","PGPASSWORD=\"\$POSTGRES_PASSWORD\" exec psql \"host=\$POSTGRES_HOST port=\$POSTGRES_PORT user=\$POSTGRES_USER dbname=$db sslmode=${PGSSLMODE:-require}\" -X -tAq -v ON_ERROR_STOP=1"],
"envFrom":[{"configMapRef":{"name":"$cm"}},{"secretRef":{"name":"$sec"}}]}]}}
JSON
)
  printf '%s\n' "$sql" | k run "$name" --rm -i --quiet --restart=Never --image="$image" --overrides="$overrides" | tr -d '\r'
  return "${PIPESTATUS[1]}"
}

# --- transactional outbox ---------------------------------------------------------------------------
outbox_pending() {  # total PENDING rows across the outbox databases
  local total=0 n db
  for db in "${OUTBOX_DBS[@]}"; do
    n=$(pg_sql "$db" "SELECT count(*) FROM outbox_events WHERE status = 'PENDING';") || return 1
    total=$((total + ${n:-0}))
  done
  echo "$total"
}
outbox_failed() {  # parked rows (kept in the DB for operator replay; reported, never deleted)
  local total=0 n db
  for db in "${OUTBOX_DBS[@]}"; do
    n=$(pg_sql "$db" "SELECT count(*) FROM outbox_events WHERE status = 'FAILED';") || return 1
    total=$((total + ${n:-0}))
  done
  echo "$total"
}

# --- scheduled business jobs (ShedLock) -------------------------------------------------------------
# Lock times are written with the database clock in UTC, exactly as ShedLock's usingDbTime() does.
jobs_freeze() {  # $1 = hours (default 6)
  local db j vals
  for db in "${!JOB_LOCKS[@]}"; do
    vals=""
    for j in ${JOB_LOCKS[$db]}; do
      vals+="${vals:+,}('$j', timezone('utc', now()) + interval '${1:-6} hours', timezone('utc', now()), '$FREEZE_OWNER')"
    done
    pg_sql "$db" "INSERT INTO shedlock (name, lock_until, locked_at, locked_by) VALUES $vals
      ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_at = EXCLUDED.locked_at,
      locked_by = EXCLUDED.locked_by;" >/dev/null || return 1
  done
}
jobs_unfreeze() {
  local db
  for db in "${!JOB_LOCKS[@]}"; do
    pg_sql "$db" "DELETE FROM shedlock WHERE locked_by = '$FREEZE_OWNER';" >/dev/null || return 1
  done
}
jobs_frozen_count() {
  local db n total=0
  for db in "${!JOB_LOCKS[@]}"; do
    n=$(pg_sql "$db" "SELECT count(*) FROM shedlock WHERE locked_by = '$FREEZE_OWNER' AND lock_until > timezone('utc', now());") || return 1
    total=$((total + ${n:-0}))
  done
  echo "$total"
}

# --- RabbitMQ -----------------------------------------------------------------------------------------
# "name<TAB>type<TAB>ready<TAB>unacked" for every queue (any cluster member answers for all queues).
rabbit_queues() {
  k exec "$RABBIT_POD" -c rabbitmq -- rabbitmqctl list_queues -q --no-table-headers \
    name type messages_ready messages_unacknowledged 2>/dev/null | tr -d '\r'
}
rabbit_backlog() {  # messages still to be consumed outside the DLQ (ready + unacked)
  has_pod "$RABBIT_POD" || { echo 0; return 0; }
  local out; out=$(rabbit_queues) || return 1
  printf '%s\n' "$out" | awk -v dlq="$DLQ_NAME" 'NF>=4 && $1!=dlq {s+=$3+$4} END {print s+0}'
}
rabbit_dlq_depth() {
  has_pod "$RABBIT_POD" || { echo 0; return 0; }
  rabbit_queues | awk -v dlq="$DLQ_NAME" '$1==dlq {print $3+$4; f=1} END {if (!f) print 0}'
}

# Port-forward the RabbitMQ management API to localhost:$RABBIT_API_PORT for the duration of a command.
# Credentials never appear on a command line: they are passed to the command through the environment.
RABBIT_API_PORT="${RABBIT_API_PORT:-15679}"
with_rabbit_api() {
  local pf rc=0 user pass
  user=$(app_config_value RABBITMQ_USER) || return 1
  pass=$(app_secret_value RABBITMQ_PASSWORD) || return 1
  k port-forward "svc/rabbitmq" "$RABBIT_API_PORT:15672" >/dev/null 2>&1 &
  pf=$!
  for _ in $(seq 1 30); do
    # (no `-o /dev/null`: with MSYS path conversion off, a native Windows curl cannot open /dev/null)
    curl -s "http://localhost:$RABBIT_API_PORT/api/overview" >/dev/null 2>&1 && break
    sleep 1
  done
  RABBIT_API="http://localhost:$RABBIT_API_PORT" RABBIT_USER="$user" RABBIT_PASS="$pass" "$@" || rc=$?
  kill "$pf" 2>/dev/null || true
  return "$rc"
}

# --- Jenkins / deployment freeze ------------------------------------------------------------------------
# The Jenkinsfile's Deploy and Rollback stages refuse to run while this namespace annotation is set.
deploy_freeze() { kk annotate namespace "$NS" "aulara.io/deploy-freeze=$1" --overwrite >/dev/null; }
deploy_unfreeze() { kk annotate namespace "$NS" "aulara.io/deploy-freeze-" >/dev/null 2>&1 || true; }
