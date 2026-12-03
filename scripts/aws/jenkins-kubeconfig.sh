#!/usr/bin/env bash
# Jenkins' access to the session cluster. Jenkins runs as LabRole, which is the nodes' EC2_LINUX access entry
# (terraform/session/eks.tf): with `aws eks update-kubeconfig` it would be a node, not a deployer. It uses
# instead the token of the ServiceAccount kube-system/jenkins-deployer (cluster-admin), which
# install-cluster-addons.sh stores in SSM (/aulara/jenkins/kube-token) for each new cluster.
#
#   ./scripts/aws/jenkins-kubeconfig.sh        # writes ~/.kube/config; waits up to WAIT_SECONDS (1800)
# Requires EKS_CLUSTER, AWS_REGION. The token is never printed.
set -euo pipefail
: "${EKS_CLUSTER:?}" "${AWS_REGION:?}"
WAIT_SECONDS="${WAIT_SECONDS:-1800}"
PARAM="${KUBE_TOKEN_PARAM:-/aulara/jenkins/kube-token}"
export AWS_PAGER=""

aws eks wait cluster-active --name "$EKS_CLUSTER" --region "$AWS_REGION"
read -r endpoint ca < <(aws eks describe-cluster --name "$EKS_CLUSTER" --region "$AWS_REGION" \
  --query 'cluster.[endpoint,certificateAuthority.data]' --output text)
mkdir -p "$HOME/.kube"; umask 077
cafile="$HOME/.kube/$EKS_CLUSTER-ca.crt"
base64 -d <<<"$ca" > "$cafile"

deadline=$((SECONDS + WAIT_SECONDS))
while :; do
  { set +x; } 2>/dev/null
  if token=$(aws ssm get-parameter --region "$AWS_REGION" --name "$PARAM" --with-decryption \
               --query Parameter.Value --output text 2>/dev/null); then
    cat > "$HOME/.kube/config" <<EOF
apiVersion: v1
kind: Config
clusters:
- name: $EKS_CLUSTER
  cluster: {server: "$endpoint", certificate-authority: "$cafile"}
users:
- name: jenkins-deployer
  user: {token: "$token"}
contexts:
- name: jenkins@$EKS_CLUSTER
  context: {cluster: $EKS_CLUSTER, user: jenkins-deployer}
current-context: jenkins@$EKS_CLUSTER
EOF
    unset token
    # A token of a previous session's cluster is rejected: keep waiting for this cluster's.
    if kubectl auth can-i '*' '*' --all-namespaces >/dev/null 2>&1; then
      echo "kubeconfig: jenkins@$EKS_CLUSTER (ServiceAccount kube-system/jenkins-deployer)"; exit 0
    fi
  fi
  [ "$SECONDS" -lt "$deadline" ] || { echo "no valid $PARAM for cluster $EKS_CLUSTER: run scripts/aws/install-cluster-addons.sh" >&2; exit 1; }
  echo "waiting for the Jenkins Kubernetes token ($PARAM, written by install-cluster-addons.sh)"
  sleep 30
done
