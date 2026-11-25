#!/usr/bin/env bash
# End-of-session FinOps teardown for the Learner Lab: preserve data, then remove everything that bills
# by the hour. Order matters:
#   1. backup.sh            — data survives the teardown (skip with SKIP_BACKUP=1)
#   2. delete namespaces    — removes the frontend LoadBalancer (NLB + public IPs) and the PVCs (EBS)
#   3. terraform destroy    — cluster, nodes, Jenkins EC2 (AWS phase; only if TERRAFORM_DESTROY=1 and
#                             infra/terraform exists). ECR, the backup bucket, DynamoDB and the state
#                             bucket live in a separate root and are deliberately KEPT (cents per month).
#   4. verify               — list anything that would still bill
#
#   DRY_RUN=1 ./scripts/aws/cleanup.sh                     # print the plan, change nothing
#   CLEANUP_CONFIRM=yes ./scripts/aws/cleanup.sh           # backup + delete namespaces
#   CLEANUP_CONFIRM=yes TERRAFORM_DESTROY=1 ./scripts/aws/cleanup.sh   # + destroy the compute stack
set -euo pipefail
source "$(dirname "$0")/lib.sh"

MONITORING_NS="${MONITORING_NS:-monitoring}"
TF_DIR="${TF_DIR:-infra/terraform}"

run() {
  if [ "${DRY_RUN:-}" = "1" ]; then echo "  [dry-run] $*"; else "$@"; fi
}

if [ "${DRY_RUN:-}" != "1" ] && [ "${CLEANUP_CONFIRM:-}" != "yes" ]; then
  die "refusing to tear down without CLEANUP_CONFIRM=yes (or preview with DRY_RUN=1)"
fi

log "1/4 backup"
if [ "${SKIP_BACKUP:-}" = "1" ]; then
  log "SKIP_BACKUP=1 — no backup taken"
else
  run "$(dirname "$0")/backup.sh"
fi

log "2/4 delete namespaces (LoadBalancer + PVCs)"
for ns in "$NS" "$MONITORING_NS"; do
  if kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} get ns "$ns" >/dev/null 2>&1; then
    run kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} delete namespace "$ns" --wait=true --timeout=300s
  else
    log "namespace $ns not present"
  fi
done

log "3/4 terraform destroy"
if [ "${TERRAFORM_DESTROY:-}" = "1" ] && [ -d "$TF_DIR" ]; then
  run terraform -chdir="$TF_DIR" destroy -auto-approve
else
  log "skipped (set TERRAFORM_DESTROY=1; requires $TF_DIR — AWS phase)"
fi

log "4/4 verify nothing billable remains in the cluster"
if [ "${DRY_RUN:-}" = "1" ]; then
  echo "  [dry-run] kubectl get svc -A (type=LoadBalancer) / kubectl get pvc -A"
else
  lbs=$(kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} get svc -A --no-headers 2>/dev/null | awk '$3=="LoadBalancer"' | wc -l)
  pvcs=$(kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} get pvc -A --no-headers 2>/dev/null | wc -l)
  log "remaining LoadBalancer services: $lbs   remaining PVCs: $pvcs"
fi
log "cleanup done"
