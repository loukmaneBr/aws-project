#!/usr/bin/env bash
# End-of-session teardown for the Learner Lab: quiesce the system, drain in-flight events, take and VERIFY
# a backup, and only then delete what bills by the hour. Any failure before the destructive phase ABORTS
# and puts the system back the way it was (traffic, autoscaling, scheduled jobs, deployments).
#
#   PHASE A — quiesce (reversible; rolled back automatically on failure)
#     1. freeze deployments      namespace annotation aulara.io/deploy-freeze (the Jenkinsfile refuses to
#                                deploy/rollback); optional Jenkins quiet-down (JENKINS_URL + JENKINS_USER +
#                                JENKINS_TOKEN in the environment)
#     2. disable autoscaling     HPA min=max=current; cluster-autoscaler (kube-system) scaled to 0
#     3. block incoming traffic  frontend + api-gateway scaled to 0 (the ALB/NLB then answers 503)
#     4. stop scheduled producers  hold every ShedLock job lock (no replica can start a business job)
#     5. drain                   wait until outbox_events has no PENDING row and every RabbitMQ queue except
#                                the DLQ is empty (DRAIN_TIMEOUT seconds, default 600)
#   PHASE B — back up and verify (abort + rollback on failure)
#     6. backup.sh               Mongo, Redis revocations, DLQ export, Postgres (kind) / RDS note; checksums;
#                                verify-backup.sh (test restore of the Mongo archive, full read of dumps, S3 copy)
#   PHASE C — destructive (only reached with a verified backup)
#     7. delete Ingresses, wait until the ALB controller removed the load balancers (AWS_VERIFY=1 checks AWS)
#     8. delete the aulara + monitoring namespaces (LoadBalancer Services, PVC-backed EBS volumes)
#     9. terraform destroy of the session layer (TERRAFORM_DESTROY=1; TF_SESSION_DIR, default terraform/session)
#    10. RDS: RDS_ACTION=stop | snapshot-delete | none (default none) through rds-lifecycle.sh
#    11. verify nothing billable remains (cluster objects; AWS resources tagged Project=aulara if AWS_VERIFY=1)
#
#   DRY_RUN=1 ./scripts/aws/cleanup.sh                     # print the plan, change nothing
#   QUIESCE_ONLY=1 CLEANUP_CONFIRM=yes ./scripts/aws/cleanup.sh   # phases A+B, then restore service (rehearsal)
#   CLEANUP_CONFIRM=yes S3_BUCKET=<bucket> TERRAFORM_DESTROY=1 RDS_ACTION=stop ./scripts/aws/cleanup.sh
#
# AWS Academy resources (MainMonitoringFunction, ModLabRole, …) are never referenced: AWS checks only list
# resources tagged Project=aulara.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

MONITORING_NS="${MONITORING_NS:-monitoring}"
TF_SESSION_DIR="${TF_SESSION_DIR:-terraform/session}"
DRAIN_TIMEOUT="${DRAIN_TIMEOUT:-600}"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"

if [ "${DRY_RUN:-}" = "1" ]; then
  sed -n '2,30p' "$0" | sed 's/^# \{0,1\}//'
  echo; echo "DRY_RUN: nothing changed. Context: $(kk config current-context 2>/dev/null || echo '?'), namespace: $NS"
  exit 0
fi
[ "${CLEANUP_CONFIRM:-}" = "yes" ] || die "refusing to tear down without CLEANUP_CONFIRM=yes (preview with DRY_RUN=1)"
k get deploy >/dev/null 2>&1 || die "cannot reach namespace $NS (context: $(kk config current-context 2>/dev/null))"
log "context=$(kk config current-context) namespace=$NS"

# ---------------------------------------------------------------- state for the rollback
declare -A SAVED_REPLICAS=() SAVED_HPA_MIN=() SAVED_HPA_MAX=()
CA_REPLICAS=""
FROZE_DEPLOYS=0 FROZE_JOBS=0 JENKINS_QUIET=0
PHASE=A

rollback() {
  local rc=$?
  [ "$PHASE" = "A" ] || [ "$PHASE" = "B" ] || return 0
  [ "$rc" -ne 0 ] || [ "${QUIESCE_ONLY:-}" = "1" ] || return 0
  if [ "$rc" -ne 0 ]; then log "ABORTED in phase $PHASE (exit $rc) — nothing was deleted; restoring service"; fi
  local d h
  for h in "${!SAVED_HPA_MIN[@]}"; do
    k patch hpa "$h" --type=merge -p "{\"spec\":{\"minReplicas\":${SAVED_HPA_MIN[$h]},\"maxReplicas\":${SAVED_HPA_MAX[$h]}}}" >/dev/null || true
  done
  for d in "${!SAVED_REPLICAS[@]}"; do
    k scale deploy "$d" --replicas="${SAVED_REPLICAS[$d]}" >/dev/null || true
  done
  if [ -n "$CA_REPLICAS" ]; then
    kk -n kube-system scale deploy cluster-autoscaler --replicas="$CA_REPLICAS" >/dev/null || true
  fi
  [ "$FROZE_JOBS" = 1 ] && { jobs_unfreeze || log "WARNING: could not release the job locks (they expire by themselves)"; }
  [ "$FROZE_DEPLOYS" = 1 ] && deploy_unfreeze
  [ "$JENKINS_QUIET" = 1 ] && jenkins_api cancelQuietDown || true
  for d in "${!SAVED_REPLICAS[@]}"; do k rollout status deploy "$d" --timeout=300s >/dev/null 2>&1 || true; done
  log "service restored (traffic, autoscaling, scheduled jobs, deployments)"
}
trap rollback EXIT

jenkins_api() {  # optional: $1 = quietDown | cancelQuietDown; credentials only via the environment
  [ -n "${JENKINS_URL:-}" ] && [ -n "${JENKINS_USER:-}" ] && [ -n "${JENKINS_TOKEN:-}" ] || return 1
  curl -sf -K - -X POST "$JENKINS_URL/$1" >/dev/null <<<"user = \"$JENKINS_USER:$JENKINS_TOKEN\""
}

# ================================================================ PHASE A — quiesce (reversible)
log "A1/5 freeze deployments"
deploy_freeze "cleanup-$STAMP"; FROZE_DEPLOYS=1
if jenkins_api quietDown; then JENKINS_QUIET=1; log "Jenkins in quiet-down (no new builds)"; else log "Jenkins quiet-down skipped (JENKINS_URL/USER/TOKEN not set) — the namespace freeze still blocks deploys"; fi

log "A2/5 disable autoscaling"
for h in $(k get hpa -o jsonpath='{.items[*].metadata.name}'); do
  SAVED_HPA_MIN[$h]=$(k get hpa "$h" -o jsonpath='{.spec.minReplicas}')
  SAVED_HPA_MAX[$h]=$(k get hpa "$h" -o jsonpath='{.spec.maxReplicas}')
  target=$(k get hpa "$h" -o jsonpath='{.spec.scaleTargetRef.name}')
  cur=$(k get deploy "$target" -o jsonpath='{.spec.replicas}'); cur=${cur:-1}; [ "$cur" -ge 1 ] || cur=1
  k patch hpa "$h" --type=merge -p "{\"spec\":{\"minReplicas\":$cur,\"maxReplicas\":$cur}}" >/dev/null
  log "  hpa/$h pinned to $cur (was ${SAVED_HPA_MIN[$h]}-${SAVED_HPA_MAX[$h]})"
done
if kk -n kube-system get deploy cluster-autoscaler >/dev/null 2>&1; then
  CA_REPLICAS=$(kk -n kube-system get deploy cluster-autoscaler -o jsonpath='{.spec.replicas}')
  kk -n kube-system scale deploy cluster-autoscaler --replicas=0 >/dev/null
  log "  cluster-autoscaler scaled to 0"
fi

log "A3/5 block incoming traffic"
for d in frontend api-gateway; do
  has_deploy "$d" || continue
  SAVED_REPLICAS[$d]=$(k get deploy "$d" -o jsonpath='{.spec.replicas}')
  k scale deploy "$d" --replicas=0 >/dev/null
done
for d in frontend api-gateway; do k wait --for=delete pod -l app="$d" --timeout=120s >/dev/null 2>&1 || true; done
log "  frontend + api-gateway at 0 replicas"

log "A4/5 stop scheduled event producers (ShedLock job locks held by $FREEZE_OWNER)"
jobs_freeze 6; FROZE_JOBS=1
log "  $(jobs_frozen_count) job locks held"

log "A5/5 drain the outbox and RabbitMQ (timeout ${DRAIN_TIMEOUT}s)"
deadline=$(( $(date +%s) + DRAIN_TIMEOUT ))
while :; do
  o=$(outbox_pending); r=$(rabbit_backlog)
  log "  outbox PENDING=$o   RabbitMQ backlog (excl. DLQ)=$r"
  [ "$o" = 0 ] && [ "$r" = 0 ] && break
  [ "$(date +%s)" -lt "$deadline" ] || die "not drained after ${DRAIN_TIMEOUT}s (outbox=$o, queues=$r)"
  sleep 5
done
failed=$(outbox_failed)
[ "$failed" = 0 ] || log "  NOTE: $failed outbox rows are parked FAILED (kept in the database for replay)"
log "  DLQ holds $(rabbit_dlq_depth) messages (exported by the backup)"

# ================================================================ PHASE B — backup + verification
PHASE=B
log "B6 backup (verified)"
backup_dir=$("$(dirname "$0")/backup.sh" | tail -1) || die "backup failed — teardown aborted"
[ -n "$backup_dir" ] && [ -d "$backup_dir" ] || die "backup produced no directory — teardown aborted"
log "  verified backup: $backup_dir${S3_BUCKET:+ (and s3://$S3_BUCKET/backups/$(basename "$backup_dir")/)}"
if [ -z "${S3_BUCKET:-}" ] && ! has_pod "$PG_POD"; then
  log "  WARNING: S3_BUCKET not set — the backup exists only on this machine"
fi

if [ "${QUIESCE_ONLY:-}" = "1" ]; then
  log "QUIESCE_ONLY=1 — stopping before the destructive phase"
  exit 0   # the EXIT trap restores service
fi

# ================================================================ PHASE C — destructive
PHASE=C
log "C7 delete Ingresses (the ALB controller removes the load balancer and its target groups)"
k delete ingress --all --wait=true --timeout=300s >/dev/null 2>&1 || true
if [ "${AWS_VERIFY:-}" = "1" ]; then
  for _ in $(seq 1 60); do
    n=$(aws elbv2 describe-load-balancers --query 'LoadBalancers[].LoadBalancerArn' --output text 2>/dev/null \
        | tr '\t' '\n' | grep -c . || true)
    left=0
    if [ "$n" -gt 0 ]; then
      left=$(aws resourcegroupstaggingapi get-resources --resource-type-filters elasticloadbalancing:loadbalancer \
        --tag-filters Key=elbv2.k8s.aws/cluster,Values="${EKS_CLUSTER:-aulara}" --query 'length(ResourceTagMappingList)' --output text)
    fi
    [ "$left" = 0 ] && break
    log "  waiting for $left load balancer(s) to be deleted"; sleep 10
  done
fi

log "C8 delete namespaces ($NS, $MONITORING_NS) — LoadBalancer Services and PVC volumes go with them"
for ns in "$NS" "$MONITORING_NS"; do
  if kk get ns "$ns" >/dev/null 2>&1; then
    kk delete namespace "$ns" --wait=true --timeout=600s
  fi
done
for _ in $(seq 1 60); do
  pv=$(kk get pv --no-headers 2>/dev/null | grep -cE " ($NS|$MONITORING_NS)/" || true)
  [ "$pv" = 0 ] && break
  log "  waiting for $pv persistent volume(s) to be released"; sleep 5
done

log "C9 terraform destroy (session layer)"
if [ "${TERRAFORM_DESTROY:-}" = "1" ]; then
  [ -d "$TF_SESSION_DIR" ] || die "TERRAFORM_DESTROY=1 but $TF_SESSION_DIR does not exist"
  terraform -chdir="$TF_SESSION_DIR" destroy -auto-approve ${TF_VAR_FILE:+-var-file="$TF_VAR_FILE"}
else
  log "  skipped (set TERRAFORM_DESTROY=1)"
fi

log "C10 RDS: ${RDS_ACTION:-none}"
case "${RDS_ACTION:-none}" in
  stop) "$(dirname "$0")/rds-lifecycle.sh" stop ;;
  snapshot-delete) RDS_DELETE_CONFIRM=yes "$(dirname "$0")/rds-lifecycle.sh" delete-with-snapshot ;;
  none) log "  RDS left as is" ;;
  *) die "unknown RDS_ACTION=${RDS_ACTION}" ;;
esac

log "C11 verify nothing billable remains"
# After the session destroy the cluster is gone: kubectl fails, which must not end the script (pipefail).
if kk get ns >/dev/null 2>&1; then
  lbs=$( { kk get svc -A --no-headers 2>/dev/null || true; } | awk '$3=="LoadBalancer"' | wc -l | tr -d ' ')
  pvcs=$( { kk get pvc -A --no-headers 2>/dev/null || true; } | wc -l | tr -d ' ')
  log "  cluster: LoadBalancer services=$lbs  PVCs=$pvcs"
else
  log "  cluster: unreachable (destroyed) — checking AWS only"
fi
if [ "${AWS_VERIFY:-}" = "1" ]; then
  # Ask each service for the live state: the tagging API keeps listing terminated instances and deleted NAT
  # gateways for up to an hour (false "STILL PRESENT" lines seen in a real run).
  left=$( {
    aws ec2 describe-instances --filters Name=tag:Project,Values=aulara \
      Name=instance-state-name,Values=pending,running,stopping,stopped \
      --query 'Reservations[].Instances[].InstanceId' --output text
    aws ec2 describe-nat-gateways --filter Name=tag:Project,Values=aulara Name=state,Values=pending,available \
      --query 'NatGateways[].NatGatewayId' --output text
    aws ec2 describe-volumes --filters Name=tag:Project,Values=aulara --query 'Volumes[].VolumeId' --output text
    aws ec2 describe-addresses --filters Name=tag:Project,Values=aulara --query 'Addresses[].AllocationId' --output text
    aws eks list-clusters --query 'clusters[?starts_with(@, `aulara`)]' --output text
  } 2>/dev/null | tr '\t' '\n' | grep -v -E '^(None)?$' || true)
  if [ -n "$left" ]; then printf '%s\n' "$left" | sed 's/^/  STILL PRESENT: /'
  else log "  no session-scoped aulara resources left"; fi
  "$(dirname "$0")/rds-lifecycle.sh" status || true
fi
log "cleanup done — backup: $backup_dir"
