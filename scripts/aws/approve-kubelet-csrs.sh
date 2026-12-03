#!/usr/bin/env bash
# Approves the kubelet serving certificates of the session's worker nodes, then waits until every kubelet
# serves TLS (kubectl logs/exec/port-forward and metrics-server need it).
#
#   ./scripts/aws/approve-kubelet-csrs.sh            # called by install-cluster-addons.sh
#   WAIT_SECONDS=0 ./scripts/aws/approve-kubelet-csrs.sh   # approve what is pending, do not wait
#
# Why: in the Learner Lab the nodes and Jenkins share LabRole, and LabRole has a cluster-admin access entry
# (additional_admin_role_names). EKS allows one access entry per role, so the nodes authenticate as
# arn:aws:sts::<account>:assumed-role/LabRole/<instance id> instead of system:node:<name>, and the EKS
# approver ignores their kubernetes.io/kubelet-serving CSRs: they stay Pending, the kubelet has no serving
# certificate ("remote error: tls: internal error"), and the Metrics API is unavailable.
#
# A CSR is approved only if ALL hold:
#   - signer kubernetes.io/kubelet-serving, not yet approved/denied, usages within the kubelet-serving set;
#   - requested by assumed-role/<NODE_ROLE_NAME>/<instance id> AND that instance is a node of this cluster
#     (its spec.providerID);
#   - subject exactly O=system:nodes, CN=system:node:<that node's name>;
#   - every SAN (DNS or IP) is one of that node's own addresses.
set -euo pipefail
source "$(dirname "$0")/lib.sh"
for c in kubectl jq openssl base64; do command -v "$c" >/dev/null || die "$c is required"; done
ROLE="${NODE_ROLE_NAME:-LabRole}"
WAIT_SECONDS="${WAIT_SECONDS:-300}"

approve_pending() {
  local nodes csrs name user req usages inst node subj sans allowed san ok
  nodes=$(kk get nodes -o json)
  csrs=$(kk get csr -o json | jq -r '.items[]
    | select(.spec.signerName == "kubernetes.io/kubelet-serving")
    | select((.status.conditions // []) | length == 0)
    | [.metadata.name, .spec.username, .spec.request, ((.spec.usages // []) | join(","))] | @tsv')
  [ -n "$csrs" ] || return 0
  while IFS=$'\t' read -r name user req usages; do
    if ! [[ "$user" =~ ^arn:aws:sts::[0-9]{12}:assumed-role/${ROLE}/(i-[0-9a-f]+)$ ]]; then
      log "  skip $name: requester $user"; continue
    fi
    inst=${BASH_REMATCH[1]}
    node=$(jq -r --arg i "$inst" '.items[] | select((.spec.providerID // "") | endswith("/" + $i)) | .metadata.name' <<<"$nodes")
    [ -n "$node" ] || { log "  skip $name: $inst is not a node of this cluster"; continue; }
    ok=1
    IFS=',' read -ra us <<<"$usages"
    for u in "${us[@]}"; do
      case "$u" in "digital signature"|"key encipherment"|"server auth") ;; *) ok=0 ;; esac
    done
    [ "$ok" = 1 ] || { log "  skip $name: usages $usages"; continue; }
    subj=$(base64 -d <<<"$req" | openssl req -noout -subject -nameopt RFC2253 2>/dev/null) || { log "  skip $name: unreadable CSR"; continue; }
    case "$subj" in
      "subject=CN=system:node:$node,O=system:nodes"|"subject=O=system:nodes,CN=system:node:$node") ;;
      *) log "  skip $name: subject $subj (node $node)"; continue ;;
    esac
    allowed=$(jq -r --arg n "$node" '.items[] | select(.metadata.name == $n) | .status.addresses[].address' <<<"$nodes")
    sans=$(base64 -d <<<"$req" | openssl req -noout -text 2>/dev/null \
      | awk '/Subject Alternative Name/ {getline; print; exit}' | tr ',' '\n' | sed -e 's/^ *//' -e 's/^DNS://' -e 's/^IP Address://')
    while IFS= read -r san; do
      [ -z "$san" ] || grep -qxF -- "$san" <<<"$allowed" || { ok=0; log "  skip $name: SAN $san is not an address of $node"; }
    done <<<"$sans"
    [ "$ok" = 1 ] || continue
    kk certificate approve "$name" >/dev/null && log "  approved $name (kubelet serving certificate of $node)"
  done <<<"$csrs"
}

serving() { kk get --raw "/api/v1/nodes/$1/proxy/healthz" >/dev/null 2>&1; }

log "kubelet serving certificates (requests from assumed-role/$ROLE)"
deadline=$((SECONDS + WAIT_SECONDS))
while :; do
  approve_pending
  missing=""
  for n in $(kk get nodes -o jsonpath='{.items[*].metadata.name}'); do serving "$n" || missing="$missing $n"; done
  [ -n "$missing" ] || { log "  every kubelet serves TLS"; exit 0; }
  [ "$SECONDS" -lt "$deadline" ] || { log "  WARN: still no serving certificate on:$missing (re-run this script)"; exit 1; }
  sleep 15
done
