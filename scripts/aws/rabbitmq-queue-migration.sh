#!/usr/bin/env bash
# Converts a RUNNING namespace from the single-broker / single-Redis datastores (local-full, DEV) to the HA
# ones (components rabbitmq-cluster + redis-sentinel, e.g. overlay local-ha / the EKS DEMO overlay) without
# losing an event or a revocation.
#
# Why a procedure: RabbitMQ refuses to redeclare an existing CLASSIC queue as QUORUM (PRECONDITION_FAILED),
# and a StatefulSet's serviceName cannot be changed in place. So:
#   1. freeze deploys, block traffic, hold the scheduled-job locks          (as cleanup.sh phase A)
#   2. drain: outbox PENDING = 0 and every queue except the DLQ empty
#   3. export the DLQ and the Redis revocation state (a verified backup)
#   4. scale every app Deployment to 0 (nobody re-declares a queue during the switch)
#   5. delete the now-empty classic queues (refuses if one still holds a message)
#   6. delete the rabbitmq + redis StatefulSets (PVCs kept), apply the target overlay
#   7. wait for the 3-member cluster and Sentinel, then the apps (they declare QUORUM queues)
#   8. republish the DLQ, restore the revocation state, release the locks and the deploy freeze
# On a FRESH cluster (every EKS session) none of this is needed: the HA overlay starts with quorum queues
# and restore.sh republishes the DLQ.
#
#   MIGRATION_CONFIRM=yes ./scripts/aws/rabbitmq-queue-migration.sh deploy/k8s/overlays/local-ha
set -euo pipefail
source "$(dirname "$0")/lib.sh"

overlay="${1:-}"
[ -d "$overlay" ] || die "usage: MIGRATION_CONFIRM=yes $0 <target-overlay-dir>"
[ "${MIGRATION_CONFIRM:-}" = "yes" ] || die "refusing without MIGRATION_CONFIRM=yes"
kk kustomize "$overlay" | grep -q 'AULARA_MESSAGING_QUEUE_TYPE: quorum' || die "$overlay does not enable quorum queues"

declare -A REPLICAS=()
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
out="${BACKUP_DIR:-backups}/migration-$STAMP"; umask 077; mkdir -p "$out"
SWITCHED=0

on_exit() {
  local rc=$?
  if [ "$rc" -ne 0 ] && [ "$SWITCHED" = 0 ]; then
    log "ABORTED before the switch — restoring the previous state"
    for d in "${!REPLICAS[@]}"; do k scale deploy "$d" --replicas="${REPLICAS[$d]}" >/dev/null || true; done
  fi
  if [ "$rc" -ne 0 ] && [ "$SWITCHED" = 1 ]; then
    log "FAILED after the switch — the overlay is applied; inspect, then re-run the remaining steps. Backup: $out"
  fi
  jobs_unfreeze >/dev/null 2>&1 || true
  deploy_unfreeze
}
trap on_exit EXIT

log "1/8 freeze deploys, block traffic, hold job locks"
deploy_freeze "queue-migration-$STAMP"
for d in "${APP_DEPLOYMENTS[@]}" frontend; do
  has_deploy "$d" && REPLICAS[$d]=$(k get deploy "$d" -o jsonpath='{.spec.replicas}')
done
for d in frontend api-gateway; do has_deploy "$d" && k scale deploy "$d" --replicas=0 >/dev/null; done
jobs_freeze 6

log "2/8 drain"
deadline=$(( $(date +%s) + ${DRAIN_TIMEOUT:-600} ))
while :; do
  o=$(outbox_pending); r=$(rabbit_backlog)
  log "  outbox PENDING=$o  queue backlog=$r"
  [ "$o" = 0 ] && [ "$r" = 0 ] && break
  [ "$(date +%s)" -lt "$deadline" ] || die "not drained (outbox=$o, queues=$r)"
  sleep 5
done

log "3/8 export the DLQ and the Redis revocation state -> $out"
with_rabbit_api py "$(dirname "$0")/rabbit_dlq.py" export "$out/rabbitmq-dlq.json" >&2
"$(dirname "$0")/redis-state.sh" backup "$out/redis-revocations.tsv"

log "4/8 scale the applications to 0"
for d in "${!REPLICAS[@]}"; do k scale deploy "$d" --replicas=0 >/dev/null; done
for d in "${!REPLICAS[@]}"; do k wait --for=delete pod -l app="$d" --timeout=180s >/dev/null 2>&1 || true; done

# A single surviving pod would re-declare the classic queues right after their deletion: require zero.
pattern="^($(printf '%s|' "${!REPLICAS[@]}" | sed 's/|$//'))-"
for _ in $(seq 1 60); do
  left=$(k get pods --no-headers 2>/dev/null | grep -cE "$pattern" || true)
  [ "$left" = 0 ] && break
  sleep 3
done
[ "$left" = 0 ] || die "$left application pods still running — not deleting queues"

log "5/8 delete the classic queues"
busy=$(rabbit_queues | awk -v dlq="$DLQ_NAME" '$2=="classic" && $1!=dlq && ($3+$4)>0' | wc -l)
[ "$busy" -eq 0 ] || die "$busy classic queues still hold messages"
SWITCHED=1
for q in $(rabbit_queues | awk '$2=="classic"{print $1}'); do
  k exec "$RABBIT_POD" -c rabbitmq -- rabbitmqctl delete_queue -q "$q" >/dev/null
done
log "  remaining queues: $(rabbit_queues | wc -l)"

log "6/8 re-create the rabbitmq and redis StatefulSets with the HA overlay"
k delete statefulset rabbitmq redis --wait=true >/dev/null
k delete service redis --ignore-not-found >/dev/null
kk apply -k "$overlay" >/dev/null
for d in "${!REPLICAS[@]}"; do k scale deploy "$d" --replicas=0 >/dev/null; done   # apply restored replicas

log "7/8 wait for the RabbitMQ cluster and Redis Sentinel"
k rollout status statefulset rabbitmq --timeout=600s >/dev/null
k rollout status statefulset redis --timeout=600s >/dev/null
# Pods turn ready as soon as their own node runs; joining the cluster can take a little longer.
for _ in $(seq 1 36); do
  members=$(k exec rabbitmq-0 -c rabbitmq -- rabbitmqctl cluster_status --formatter json 2>/dev/null \
    | py -c 'import json,sys; print(len(json.load(sys.stdin)["running_nodes"]))' 2>/dev/null || echo 0)
  [ "$members" = 3 ] && break
  sleep 5
done
[ "$members" = 3 ] || die "RabbitMQ cluster has $members running members, expected 3"
"$(dirname "$0")/redis-state.sh" restore "$out/redis-revocations.tsv"
for d in "${!REPLICAS[@]}"; do [ "$d" = frontend ] || [ "$d" = api-gateway ] || k scale deploy "$d" --replicas="${REPLICAS[$d]}" >/dev/null; done
for d in "${!REPLICAS[@]}"; do [ "$d" = frontend ] || [ "$d" = api-gateway ] || k rollout status deploy "$d" --timeout=600s >/dev/null; done
nonq=$(rabbit_queues | awk '$2!="quorum"' | wc -l)
[ "$nonq" -eq 0 ] || die "$nonq queues are not quorum queues"
log "  $(rabbit_queues | wc -l) queues, all quorum, on 3 members"

log "8/8 republish the DLQ, reopen traffic, release the locks"
with_rabbit_api py "$(dirname "$0")/rabbit_dlq.py" republish "$out/rabbitmq-dlq.json" >&2
for d in frontend api-gateway; do [ -n "${REPLICAS[$d]:-}" ] && k scale deploy "$d" --replicas="${REPLICAS[$d]}" >/dev/null; done
for d in frontend api-gateway; do [ -n "${REPLICAS[$d]:-}" ] && k rollout status deploy "$d" --timeout=300s >/dev/null; done
log "migration complete — backup of the exported state: $out"
