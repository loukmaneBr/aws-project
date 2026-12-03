#!/usr/bin/env bash
# Deploys Aulara to the session's EKS cluster and prints the new ALB hostname for the Namecheap CNAME.
#
#   ./scripts/aws/deploy-eks.sh dev|demo
#
# Reads (no value is ever written to git):
#   Terraform outputs   foundation: ecr_registry, app_domain, acm_certificate_arn, backups_bucket
#                       database:   db_host, master_username, master_password (sensitive)
#   Environment         AULARA_POSTGRES_PASSWORD, AULARA_RABBITMQ_PASSWORD, AULARA_JWT_SECRET,
#                       AULARA_PLATFORM_ADMIN_EMAIL, AULARA_PLATFORM_ADMIN_PASSWORD
#                       optional: AULARA_EMAIL_API_KEY, AULARA_BOOTSTRAP_ADMIN_EMAIL/_PASSWORD/_NAME
#                       demo:     AULARA_REDIS_PASSWORD, AULARA_RABBITMQ_ERLANG_COOKIE (if RABBITMQ_CLUSTER=1)
#   Required            IMAGE_TAG (the git-commit tag Jenkins pushed to ECR)
#   Options             RABBITMQ_CLUSTER=1 (demo),
#                       HTTPS=0 (HTTP only, e.g. while the certificate is still PENDING_VALIDATION),
#                       HTTPS=auto (HTTPS only if ACM reports the certificate ISSUED, else HTTP — Jenkins),
#                       TF_DIR (default terraform: `terraform output` in an initialised checkout),
#                       TF_STATE_BUCKET (read the outputs from the S3 state objects with aws + jq — Jenkins),
#                       SECRETS_SSM_PATH (e.g. /aulara/dev: load the AULARA_* variables above from SSM
#                         Parameter Store, SecureString — Jenkins),
#                       RENDER_ONLY=1 (write the final manifest to stdout and exit — no cluster needed)
#
# Order: namespace -> Secret rds-master -> db-init Job (RDS role + databases) -> application -> rollouts ->
# ALB hostname (show-endpoint.sh). The rendered secrets file exists only during the apply (mode 600).
set -euo pipefail
source "$(dirname "$0")/lib.sh"

env_name="${1:-}"
case "$env_name" in dev|demo) ;; *) die "usage: $0 dev|demo" ;; esac
overlay="deploy/k8s/overlays/eks-$env_name"
[ "$env_name" = demo ] && [ "${RABBITMQ_CLUSTER:-0}" = 1 ] && overlay="deploy/k8s/overlays/eks-demo-mq"
[ -d "$overlay" ] || die "run from the repository root ($overlay not found)"
TF_DIR="${TF_DIR:-terraform}"

# ---------------------------------------------------------------- inputs
tfout() {  # $1 = layer, $2 = output name
  if [ -n "${TFOUT_STUB:-}" ]; then py -c "import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]][sys.argv[3]])" "$TFOUT_STUB" "$1" "$2"; return; fi
  if [ -n "${TF_STATE_BUCKET:-}" ]; then   # no Terraform needed: the outputs are stored in the state object
    aws s3 cp --only-show-errors "s3://$TF_STATE_BUCKET/$1/terraform.tfstate" - | jq -er --arg k "$2" '.outputs[$k].value'
    return
  fi
  terraform -chdir="$TF_DIR/$1" output -raw "$2"
}
need() { [ -n "${!1:-}" ] || die "environment variable $1 is required"; }

if [ -n "${SECRETS_SSM_PATH:-}" ]; then   # /aulara/<env>/AULARA_JWT_SECRET ... -> exported, never printed
  ssm=$(aws ssm get-parameters-by-path --path "$SECRETS_SSM_PATH" --with-decryption --output json \
        | jq -r '.Parameters[] | (.Name | split("/") | last) as $k | select($k | test("^AULARA_[A-Z0-9_]+$"))
                 | "export \($k)=\(.Value | @sh)"') || die "cannot read SSM parameters under $SECRETS_SSM_PATH"
  eval "$ssm"; unset ssm
fi

for v in AULARA_POSTGRES_PASSWORD AULARA_RABBITMQ_PASSWORD AULARA_JWT_SECRET AULARA_PLATFORM_ADMIN_EMAIL AULARA_PLATFORM_ADMIN_PASSWORD; do need "$v"; done
if [ "$env_name" = demo ]; then need AULARA_REDIS_PASSWORD; fi
if [ "${RABBITMQ_CLUSTER:-0}" = 1 ]; then need AULARA_RABBITMQ_ERLANG_COOKIE; fi

ECR_REGISTRY=$(tfout foundation ecr_registry)
APP_DOMAIN=$(tfout foundation app_domain)
ACM_CERT_ARN=$(tfout foundation acm_certificate_arn)
POSTGRES_HOST=$(tfout database db_host)
need IMAGE_TAG   # the git-commit tag Jenkins pushed to ECR (Jenkins never pushes "latest")
HTTPS="${HTTPS:-1}"
if [ "$HTTPS" = auto ]; then   # an ALB listener cannot use a certificate that is still PENDING_VALIDATION
  cert_status=NONE
  [ -z "$ACM_CERT_ARN" ] || cert_status=$(aws acm describe-certificate --certificate-arn "$ACM_CERT_ARN" \
      --query Certificate.Status --output text 2>/dev/null || echo UNKNOWN)
  if [ "$cert_status" = ISSUED ]; then HTTPS=1; else HTTPS=0; log "ACM certificate $cert_status - deploying HTTP only"; fi
fi
export APP_DOMAIN   # read by show-endpoint.sh
[ "$HTTPS" = 0 ] || [ -n "$ACM_CERT_ARN" ] || die "no ACM certificate in the foundation outputs (enable_https=false?) — use HTTPS=0"

# ---------------------------------------------------------------- render
gen="$overlay/generated"
cleanup_gen() { rm -rf "$gen"; }
trap cleanup_gen EXIT
mkdir -p "$gen"
(
  umask 077
  {
    echo "POSTGRES_PASSWORD=$AULARA_POSTGRES_PASSWORD"
    echo "RABBITMQ_PASSWORD=$AULARA_RABBITMQ_PASSWORD"
    echo "JWT_SECRET=$AULARA_JWT_SECRET"
    echo "AULARA_PLATFORM_ADMIN_EMAIL=$AULARA_PLATFORM_ADMIN_EMAIL"
    echo "AULARA_PLATFORM_ADMIN_PASSWORD=$AULARA_PLATFORM_ADMIN_PASSWORD"
    [ -z "${AULARA_EMAIL_API_KEY:-}" ] || echo "EMAIL_API_KEY=$AULARA_EMAIL_API_KEY"
    [ -z "${AULARA_BOOTSTRAP_ADMIN_EMAIL:-}" ] || echo "AULARA_BOOTSTRAP_ADMIN_EMAIL=$AULARA_BOOTSTRAP_ADMIN_EMAIL"
    [ -z "${AULARA_BOOTSTRAP_ADMIN_PASSWORD:-}" ] || echo "AULARA_BOOTSTRAP_ADMIN_PASSWORD=$AULARA_BOOTSTRAP_ADMIN_PASSWORD"
    [ -z "${AULARA_BOOTSTRAP_ADMIN_NAME:-}" ] || echo "AULARA_BOOTSTRAP_ADMIN_NAME=$AULARA_BOOTSTRAP_ADMIN_NAME"
    if [ -n "${AULARA_REDIS_PASSWORD:-}" ]; then
      echo "SPRING_DATA_REDIS_PASSWORD=$AULARA_REDIS_PASSWORD"
      echo "SPRING_DATA_REDIS_SENTINEL_PASSWORD=$AULARA_REDIS_PASSWORD"
    fi
    [ -z "${AULARA_RABBITMQ_ERLANG_COOKIE:-}" ] || echo "RABBITMQ_ERLANG_COOKIE=$AULARA_RABBITMQ_ERLANG_COOKIE"
  } > "$gen/secrets.env"
)

substitute() {  # fills the __X__ placeholders; HTTPS=0 drops the TLS annotations and the 443 listener
  sed -e "s#__ECR_REGISTRY__#$ECR_REGISTRY#g" -e "s#__IMAGE_TAG__#$IMAGE_TAG#g" \
      -e "s#__APP_DOMAIN__#$APP_DOMAIN#g" -e "s#__POSTGRES_HOST__#$POSTGRES_HOST#g" \
      -e "s#__ACM_CERT_ARN__#$ACM_CERT_ARN#g" \
  | if [ "$HTTPS" = 0 ]; then
      sed -e '/alb.ingress.kubernetes.io\/certificate-arn:/d' -e '/alb.ingress.kubernetes.io\/ssl-redirect:/d' \
          -e '/alb.ingress.kubernetes.io\/ssl-policy:/d' \
          -e 's#alb.ingress.kubernetes.io/listen-ports: .*#alb.ingress.kubernetes.io/listen-ports: '"'"'[{"HTTP": 80}]'"'"'#' \
          -e "s#CORS_ALLOWED_ORIGINS: https://#CORS_ALLOWED_ORIGINS: http://#"
    else cat; fi
}

manifest=$(kk kustomize "$overlay" | substitute)
left=$(printf '%s\n' "$manifest" | grep -o '__[A-Z_]*__' | sort -u | tr '\n' ' ' || true)
[ -z "$left" ] || die "unfilled placeholders: $left"
job=$(substitute < deploy/k8s/eks/db-init-job.yaml)

if [ "${RENDER_ONLY:-}" = 1 ]; then
  printf '%s\n---\n%s\n' "$job" "$manifest"
  exit 0
fi

# ---------------------------------------------------------------- apply
ctx=$(kk config current-context)
case "$ctx" in *"$(tfout session cluster_name 2>/dev/null || echo aulara)"*) ;; *) die "kubectl context '$ctx' is not the session cluster (run the kubeconfig_command output)";; esac
log "context $ctx — deploying $overlay (images $ECR_REGISTRY/*:$IMAGE_TAG, https=$HTTPS)"

kk create namespace "$NS" --dry-run=client -o yaml | kk apply -f - >/dev/null   # labels come with the full apply

log "1/4 RDS initialisation (role aulara_app + 6 databases)"
kk -n "$NS" create secret generic rds-master \
  --from-literal=username="$(tfout database master_username)" \
  --from-literal=password="$(tfout database master_password)" \
  --from-literal=app_password="$AULARA_POSTGRES_PASSWORD" \
  --dry-run=client -o yaml | kk apply -f - >/dev/null
k delete job db-init --ignore-not-found >/dev/null
printf '%s\n' "$job" | kk apply -f - >/dev/null
k wait --for=condition=complete job/db-init --timeout=300s >/dev/null || { k logs job/db-init --tail=30 >&2; die "db-init failed"; }
k logs job/db-init --tail=1 >&2

log "2/4 application"
printf '%s\n' "$manifest" | kk apply -f - >/dev/null

log "3/4 rollouts"
for d in organization-service user-service course-service session-service subscription-service \
         payment-service notification-service api-gateway frontend; do
  k rollout status deploy "$d" --timeout=600s >/dev/null && log "  $d ready"
done

log "4/4 public endpoint"
"$(dirname "$0")/show-endpoint.sh"
