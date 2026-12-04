#!/usr/bin/env bash
# Helm add-ons of a fresh session cluster (run from CloudShell after `terraform apply` of the session layer,
# BEFORE deploy-eks.sh — the Ingress needs the AWS Load Balancer Controller).
#
#   ./scripts/aws/install-cluster-addons.sh dev|demo
#
#   - AWS Load Balancer Controller (kube-system): creates the ALB from the Ingress. No IRSA / Pod Identity in
#     the Learner Lab: it uses the node role (LabRole) through IMDSv2 (hop limit 2, set by Terraform); the
#     region and VPC are passed explicitly so it does not depend on metadata lookups.
#   - kube-prometheus-stack (monitoring) with deploy/k8s/monitoring/eks-values.yaml, then the Aulara
#     ServiceMonitor, PrometheusRule and Grafana dashboard (deploy/k8s/monitoring).
#   - Cluster Autoscaler (only if CLUSTER_AUTOSCALER=1; requires enable_cluster_autoscaler in Terraform).
#
# Chart versions: pin them for the defence (LBC_CHART_VERSION, KPS_CHART_VERSION, CA_CHART_VERSION); empty
# means the latest chart. Requires helm (CloudShell: see terraform/README.md).
set -euo pipefail
source "$(dirname "$0")/lib.sh"

env_name="${1:-}"
case "$env_name" in dev|demo) ;; *) die "usage: $0 dev|demo" ;; esac
TF_DIR="${TF_DIR:-terraform}"
command -v helm >/dev/null || die "helm is required"
VPC_ID=$(terraform -chdir="$TF_DIR/session" output -raw vpc_id)
CLUSTER=$(terraform -chdir="$TF_DIR/session" output -raw cluster_name)
REGION="${AWS_REGION:-us-east-1}"
replicas=$([ "$env_name" = demo ] && echo 2 || echo 1)
ver() { [ -n "${1:-}" ] && echo "--version $1" || true; }

# Jenkins' Kubernetes identity. Jenkins runs as LabRole, which is the nodes' EC2_LINUX access entry
# (terraform/session/eks.tf), so it deploys with this ServiceAccount's token, read from SSM by
# scripts/aws/jenkins-kubeconfig.sh. A new cluster every session -> a new token, overwritten here.
log "Jenkins ServiceAccount kube-system/jenkins-deployer (token -> SSM /aulara/jenkins/kube-token)"
kubectl -n kube-system create serviceaccount jenkins-deployer --dry-run=client -o yaml | kubectl apply -f - >/dev/null
kubectl create clusterrolebinding jenkins-deployer --clusterrole=cluster-admin \
  --serviceaccount=kube-system:jenkins-deployer --dry-run=client -o yaml | kubectl apply -f - >/dev/null
kubectl apply -f - >/dev/null <<'EOF'
apiVersion: v1
kind: Secret
metadata:
  name: jenkins-deployer-token
  namespace: kube-system
  annotations: {kubernetes.io/service-account.name: jenkins-deployer}
type: kubernetes.io/service-account-token
EOF
for _ in $(seq 1 30); do
  tok=$(kubectl -n kube-system get secret jenkins-deployer-token -o jsonpath='{.data.token}' 2>/dev/null || true)
  [ -n "$tok" ] && break; sleep 2
done
[ -n "$tok" ] || die "the token of jenkins-deployer was not generated"
tokfile=$(mktemp); chmod 600 "$tokfile"
base64 -d <<<"$tok" > "$tokfile"; unset tok
aws ssm put-parameter --region "$REGION" --name /aulara/jenkins/kube-token --type SecureString \
  --value "file://$tokfile" --overwrite >/dev/null
rm -f "$tokfile"

# Kubelet serving certificates (kubectl logs/exec, metrics-server): issued by EKS once the nodes authenticate
# as system:node (EC2_LINUX entry). Check that every kubelet answers over TLS.
log "kubelet serving certificates"
for _ in $(seq 1 40); do
  missing=""
  for n in $(kubectl get nodes -o jsonpath='{.items[*].metadata.name}'); do
    kubectl get --raw "/api/v1/nodes/$n/proxy/healthz" >/dev/null 2>&1 || missing="$missing $n"
  done
  [ -z "$missing" ] && break
  sleep 15
done
[ -z "$missing" ] && log "  every kubelet serves TLS" \
  || log "WARN: no serving certificate yet on:$missing (kubectl get csr; nodes must authenticate as system:node)"

helm repo add eks https://aws.github.io/eks-charts >/dev/null
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts >/dev/null
helm repo update >/dev/null

# A run stopped mid-install (CloudShell closes idle sessions and kills everything) leaves the release
# "pending-*", and every later `helm upgrade --install` fails "another operation is in progress".
helm_unstick() {  # $1 release, $2 namespace
  local s
  s=$(helm status "$1" -n "$2" -o json 2>/dev/null | jq -r '.info.status // empty' || true)
  case "$s" in
    pending-install) log "  $1: interrupted first install — removing it to start again"; helm uninstall "$1" -n "$2" --wait >/dev/null ;;
    failed)   # a first install that failed has nothing to upgrade from: start it again cleanly
      if [ "$(helm history "$1" -n "$2" -o json 2>/dev/null | jq '[.[] | select(.status == "deployed" or .status == "superseded")] | length')" = 0 ]; then
        log "  $1: its only install failed — removing it to start again"; helm uninstall "$1" -n "$2" --wait >/dev/null
      fi ;;
    pending-upgrade|pending-rollback) log "  $1: interrupted $s — rolling back"; helm rollback "$1" -n "$2" --wait >/dev/null ;;
  esac
}
helm_unstick aws-load-balancer-controller kube-system   # kube-prometheus-stack: before each attempt below

# The controller's admission webhook intercepts every Service. Its chart (3.x) defaults to keepTLSSecret=false:
# every upgrade issues a new CA to the webhook configuration while the running pods keep serving the old
# certificate until the kubelet refreshes the mounted secret (~1-2 min) — every Service creation then fails
# x509 "unknown authority" (seen in a real re-run). So: keep the secret, and do not upgrade a release that is
# already deployed with the same settings (a re-run of lab.sh up must change nothing).
lbc_status=$(helm status aws-load-balancer-controller -n kube-system -o json 2>/dev/null | jq -r '.info.status // empty' || true)
lbc_have=$(helm get values aws-load-balancer-controller -n kube-system -o json 2>/dev/null \
  | jq -r '[.clusterName, .region, .vpcId, (.replicaCount|tostring), (.keepTLSSecret|tostring)] | join(" ")' 2>/dev/null || true)
lbc_chart=$(helm list -n kube-system -f '^aws-load-balancer-controller$' -o json 2>/dev/null | jq -r '.[0].chart // empty' || true)
if [ "$lbc_status" = deployed ] && [ "$lbc_have" = "$CLUSTER $REGION $VPC_ID $replicas true" ] \
   && { [ -z "${LBC_CHART_VERSION:-}" ] || [ "$lbc_chart" = "aws-load-balancer-controller-$LBC_CHART_VERSION" ]; }; then
  log "AWS Load Balancer Controller: already deployed with these settings ($lbc_chart) — left as is"
else
  log "AWS Load Balancer Controller ($replicas replica(s))"
  # shellcheck disable=SC2046
  helm upgrade --install aws-load-balancer-controller eks/aws-load-balancer-controller -n kube-system \
    $(ver "${LBC_CHART_VERSION:-}") \
    --set clusterName="$CLUSTER" --set region="$REGION" --set vpcId="$VPC_ID" \
    --set replicaCount="$replicas" --set serviceAccount.create=true --set keepTLSSecret=true \
    --set resources.requests.cpu=50m --set resources.requests.memory=96Mi --set resources.limits.memory=256Mi \
    --wait --timeout 5m
fi

log "kube-prometheus-stack"
kk create namespace monitoring --dry-run=client -o yaml | kk apply -f - >/dev/null
# Wait until the webhook accepts Services (server-side dry run: goes through the webhook, creates nothing).
# Three successes in a row, 10 s apart: the API server picks up a changed webhook configuration a moment
# after helm returns, so a single early success proved nothing in a real run.
ok=0
for i in $(seq 1 30); do
  if kk -n monitoring create service clusterip aulara-webhook-probe --tcp=80 --dry-run=server -o name >/dev/null 2>&1; then
    ok=$((ok + 1))
  else
    ok=0
  fi
  [ "$ok" -ge 3 ] && break
  [ "$i" -lt 30 ] || die "the AWS Load Balancer Controller webhook still rejects Services after 5 min — kubectl -n kube-system logs deploy/aws-load-balancer-controller"
  sleep 10
done
# Prometheus' volume uses the gp3 StorageClass, otherwise created only by the application deployment (Jenkins,
# later): without it the operator never creates the Prometheus StatefulSet ("storage class gp3 does not exist").
kk apply -f deploy/k8s/components/eks/storageclass.yaml >/dev/null
# Up to 3 attempts: a transient webhook or API error must not end the whole `lab.sh up`.
for attempt in 1 2 3; do
  helm_unstick kube-prometheus-stack monitoring
  # shellcheck disable=SC2046
  if helm upgrade --install kube-prometheus-stack prometheus-community/kube-prometheus-stack -n monitoring \
       $(ver "${KPS_CHART_VERSION:-}") -f deploy/k8s/monitoring/eks-values.yaml --wait --timeout 10m; then
    break
  fi
  [ "$attempt" -lt 3 ] || die "kube-prometheus-stack failed 3 times (errors above)"
  log "  kube-prometheus-stack attempt $attempt failed — retrying in 30 s"
  sleep 30
done
kk apply -k deploy/k8s/monitoring >/dev/null
log "  Grafana: kubectl -n monitoring port-forward svc/kube-prometheus-stack-grafana 3000:80"

if [ "${CLUSTER_AUTOSCALER:-0}" = 1 ]; then
  log "Cluster Autoscaler (bounded by the node group max size)"
  helm repo add autoscaler https://kubernetes.github.io/autoscaler >/dev/null && helm repo update >/dev/null
  # shellcheck disable=SC2046
  helm upgrade --install cluster-autoscaler autoscaler/cluster-autoscaler -n kube-system \
    $(ver "${CA_CHART_VERSION:-}") \
    --set autoDiscovery.clusterName="$CLUSTER" --set awsRegion="$REGION" \
    --set extraArgs.balance-similar-node-groups=true --set extraArgs.skip-nodes-with-local-storage=false \
    --wait --timeout 5m
fi
log "add-ons ready"
