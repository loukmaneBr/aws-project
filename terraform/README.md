# Terraform — Aulara on AWS Academy (EKS)

Four independent roots with their own state (S3 `aulara-tfstate-<account>`, native S3 locking):

| Root | Lifecycle | Contents | Idle cost |
|---|---|---|---|
| `bootstrap/` | once (local state) | state bucket: versioned, encrypted, TLS-only, public access blocked | ~$0 |
| `foundation/` | once, kept | VPC + 6 subnets + IGW + route tables, S3/DynamoDB gateway endpoints, security groups, 9 ECR repos (lifecycle), backups bucket (lifecycle), DynamoDB `aulara-audit` / `aulara-incidents`, SNS `aulara-alerts`, Lambda `aulara-remediation`, **ACM certificate** | ~$0.30–0.50/month |
| `database/` | create once, stop between sessions | RDS PostgreSQL 17 (`aulara-db`), subnet group, `rds.force_ssl=1` | ~$2.30/month stopped |
| `session/` | every session: apply → destroy | NAT Gateway + EIP + routes, EKS 1.37 + node group + add-ons, Jenkins (optional), CloudWatch alarms | $0 after destroy |

The **ALB** is created by the AWS Load Balancer Controller from the Kubernetes Ingress during the deployment
and removed by `scripts/aws/cleanup.sh` (it deletes the Ingress before `terraform destroy`) — session-scoped,
not owned by Terraform. DNS stays at **Namecheap** (no Route 53, no Namecheap API).

Run everything from **CloudShell** in the repository root (`helm` and `terraform` installed in `$HOME`;
keep `TF_PLUGIN_CACHE_DIR=/tmp/tf-plugins` — the AWS provider is too large for the 1 GB home).

## 1. Once — state bucket, foundation, certificate, database

```bash
terraform -chdir=terraform/bootstrap init && terraform -chdir=terraform/bootstrap apply
BUCKET=$(terraform -chdir=terraform/bootstrap output -raw state_bucket)

# set domain_name / app_subdomain in terraform/environments/foundation.tfvars first
terraform -chdir=terraform/foundation init -backend-config="bucket=$BUCKET"
terraform -chdir=terraform/foundation apply -var-file=../environments/foundation.tfvars
terraform -chdir=terraform/foundation output -raw namecheap_instructions
```

### Namecheap — certificate validation (once)
Namecheap → Domain List → *your domain* → **Manage** → **Advanced DNS** → **Add New Record**:

| Type | Host (from the output) | Value (from the output) | TTL |
|---|---|---|---|
| CNAME Record | `_xxxxxxxx.app` | `_yyyyyyyy.zzzz.acm-validations.aws` | Automatic |

Namecheap appends the domain to the Host automatically — enter exactly the `namecheap_host` value. Keep this
record forever: ACM uses it to renew the certificate. Then check (5–30 min):

```bash
terraform -chdir=terraform/foundation apply -var-file=../environments/foundation.tfvars \
  -var wait_for_certificate_validation=true          # returns when the certificate is ISSUED
terraform -chdir=terraform/foundation output acm_certificate_status
```

Until it is `ISSUED`, deploy with `HTTPS=0` (an ALB listener cannot use a pending certificate).

```bash
terraform -chdir=terraform/database init -backend-config="bucket=$BUCKET"
terraform -chdir=terraform/database apply -var-file=../environments/dev.tfvars -var state_bucket=$BUCKET
```

## 2. Every session

```bash
ENV=dev                                                  # or demo
./scripts/aws/rds-lifecycle.sh start
terraform -chdir=terraform/session init -backend-config="bucket=$BUCKET"
terraform -chdir=terraform/session apply -var-file=../environments/$ENV.tfvars -var state_bucket=$BUCKET   # ~20 min
$(terraform -chdir=terraform/session output -raw kubeconfig_command)
./scripts/aws/install-cluster-addons.sh $ENV             # ALB controller + kube-prometheus-stack

# application secrets: from your own secret store / shell, never from git
export AULARA_POSTGRES_PASSWORD=… AULARA_RABBITMQ_PASSWORD=… AULARA_JWT_SECRET=… \
       AULARA_PLATFORM_ADMIN_EMAIL=… AULARA_PLATFORM_ADMIN_PASSWORD=…  [AULARA_REDIS_PASSWORD=… for demo]
IMAGE_TAG=<jenkins build number> ./scripts/aws/deploy-eks.sh $ENV
RESTORE_CONFIRM=yes ./scripts/aws/restore.sh s3://<backups bucket>/backups/<last stamp>
```

`deploy-eks.sh` ends with the **ALB DNS name** of this session:

```
 Namecheap > Domain List > aulara.study > Manage > Advanced DNS > CNAME Record
     Host:   app
     Value:  aulara-alb-1234567890.us-east-1.elb.amazonaws.com
     TTL:    1 min
```

Edit the `app` CNAME at Namecheap to this value (the ALB, hence its name, is new every session), wait ~1–5 min,
open `https://app.<domain>` — `http://` answers 301 to `https://`. Re-print at any time with
`./scripts/aws/show-endpoint.sh`.

## 3. End of session

```bash
CLEANUP_CONFIRM=yes S3_BUCKET=<backups bucket> TERRAFORM_DESTROY=1 TF_SESSION_DIR=terraform/session \
  TF_VAR_FILE=../environments/$ENV.tfvars RDS_ACTION=stop AWS_VERIFY=1 ./scripts/aws/cleanup.sh
```
(`TF_VAR_state_bucket=$BUCKET` must be exported for the destroy.)

## Fallbacks
- NAT Gateway refused by the lab → `network_mode = "public-nodes"` in the tfvars (nodes in the public subnets
  with public IPs, no inbound rule).
- ALB controller refused (LabRole permissions) → deploy the frontend as a `LoadBalancer` Service (NLB) and
  serve HTTP only; see `docs/AWS_ARCHITECTURE.md` §3.3.

## Validated locally (no AWS call)
`terraform fmt` + `init -backend=false` + `validate` on the four roots (Terraform 1.17.1, AWS provider 6.72.0),
the Jenkins user-data template rendered and `bash -n`-checked. Nothing here has been applied.
