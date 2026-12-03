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

# Kubelet serving certificates first: the EKS approver ignores them in the lab (nodes share LabRole's admin
# access entry), and without them kubectl logs/exec and metrics-server fail with "tls: internal error".
"$(dirname "$0")/approve-kubelet-csrs.sh" || log "WARN: kubelet certificates incomplete - re-run scripts/aws/approve-kubelet-csrs.sh"

helm repo add eks https://aws.github.io/eks-charts >/dev/null
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts >/dev/null
helm repo update >/dev/null

log "AWS Load Balancer Controller ($replicas replica(s))"
# shellcheck disable=SC2046
helm upgrade --install aws-load-balancer-controller eks/aws-load-balancer-controller -n kube-system \
  $(ver "${LBC_CHART_VERSION:-}") \
  --set clusterName="$CLUSTER" --set region="$REGION" --set vpcId="$VPC_ID" \
  --set replicaCount="$replicas" --set serviceAccount.create=true \
  --set resources.requests.cpu=50m --set resources.requests.memory=96Mi --set resources.limits.memory=256Mi \
  --wait --timeout 5m

log "kube-prometheus-stack"
kk create namespace monitoring --dry-run=client -o yaml | kk apply -f - >/dev/null
# shellcheck disable=SC2046
helm upgrade --install kube-prometheus-stack prometheus-community/kube-prometheus-stack -n monitoring \
  $(ver "${KPS_CHART_VERSION:-}") -f deploy/k8s/monitoring/eks-values.yaml --wait --timeout 10m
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
