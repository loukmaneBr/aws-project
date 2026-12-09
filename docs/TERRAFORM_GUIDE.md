# Terraform guide — every file, every line

This document explains the whole `terraform/` directory of the Aulara AWS project: why it is split the way it
is, what each file does, and what every line (or tightly related group of lines) means. Line numbers refer to
the files as committed on `main` (commit `9af19c2` and later). Read it top to bottom once; afterwards use the
table of contents as a reference.

> Nothing described here has been applied to AWS yet. The code was checked locally with `terraform fmt`,
> `terraform init -backend=false` and `terraform validate` (Terraform 1.17.1, AWS provider 6.72.0).

## Contents
1. [Terraform in five minutes](#1-terraform-in-five-minutes)
2. [Why four layers](#2-why-four-layers)
3. [Directory map](#3-directory-map)
4. [Layer 0 — the S3 buckets](#4-layer-0--the-s3-buckets-scriptsawsbootstrap-bucketssh-aws-cli)
5. [Layer 1 — `foundation/`](#5-layer-1--foundation)
6. [Layer 2 — `database/`](#6-layer-2--database)
7. [Layer 3 — `session/`](#7-layer-3--session)
8. [`environments/*.tfvars`](#8-environmentstfvars)
9. [Lock files `.terraform.lock.hcl`](#9-lock-files-terraformlockhcl)
10. [What is deliberately *not* in Terraform](#10-what-is-deliberately-not-in-terraform)
11. [Order of operations and dependency graph](#11-order-of-operations-and-dependency-graph)
12. [Glossary of functions and meta-arguments used](#12-glossary-of-functions-and-meta-arguments-used)
13. [Known limits and things to verify in the lab](#13-known-limits-and-things-to-verify-in-the-lab)

---

## 1. Terraform in five minutes

| Concept | Meaning in this project |
|---|---|
| **Root module** | A directory you run `terraform` in. We have three: `foundation`, `database`, `session` (the S3 buckets come from a CLI script, §4). Every `.tf` file in a directory is read together — the split into `network.tf`, `security.tf`… is only for humans. |
| **Provider** | Plugin that talks to an API. `hashicorp/aws` (AWS), `hashicorp/random` (generates the RDS password), `hashicorp/archive` (zips the Lambda code). |
| **Resource** (`resource "type" "name"`) | Something Terraform creates, updates and destroys. Address: `type.name`, e.g. `aws_vpc.main`. |
| **Data source** (`data "type" "name"`) | Something Terraform only *reads* (an existing IAM role, the account ID, another layer's outputs). Never created or destroyed. |
| **Variable** (`variable "x"`) | Input. Value from `-var`, a `.tfvars` file, `TF_VAR_x` env var, or the `default`. Referenced as `var.x`. |
| **Local** (`locals { y = … }`) | Named expression computed inside the module. Referenced as `local.y`. |
| **Output** (`output "z"`) | Value printed after `apply` and readable by other layers (`terraform_remote_state`) and scripts (`terraform output -json`). |
| **State** | JSON file mapping each resource address to the real AWS object ID. Without it Terraform cannot know what it created. Stored in S3 here. |
| **Backend** | Where the state lives (`backend "s3"`). |
| **Plan / apply / destroy** | Compute the difference between code and reality / make it so / delete everything in this root's state. |
| `count`, `for_each` | Create 0..N copies of a resource. `count = cond ? 1 : 0` is the idiom for an optional resource; it is then addressed `x[0]`. |
| `depends_on` | Explicit ordering when Terraform cannot infer it from references. |
| `lifecycle` | Per-resource behaviour: `prevent_destroy`, `ignore_changes`, `create_before_destroy`. |

Terraform builds a dependency graph from references (`aws_subnet.public[0].id` inside another resource means
"create the subnet first") and creates independent things in parallel.

---

## 2. Why four layers

The AWS Academy Learner Lab gives a budget and **stops the lab after each session** (≈4 h). Things that are
expensive while running (EKS control plane $0.10/h, EC2 nodes, NAT Gateway) must be destroyed at the end of
every session; things that are free or nearly free when idle (VPC, ECR images, S3, a stopped RDS) should be
kept so the next session starts fast and keeps its data. One state per lifecycle avoids ever destroying the
wrong thing:

| Layer | Created | Destroyed | Idle cost | Why separate |
|---|---|---|---|---|
| bootstrap (`scripts/aws/bootstrap-buckets.sh`) | once | never | ~$0 | The state bucket cannot hold its own creation state (chicken and egg), and the lab forbids managing S3 buckets with Terraform (§4) — so an AWS CLI script creates the state **and** backups buckets. |
| `foundation` | once | only when abandoning the project | ~$0.30–0.50/month | Network, security groups, ECR, backups, DynamoDB, SNS, Lambda, ACM certificate. A `session` destroy must never touch these. |
| `database` | once | rarely (snapshot + delete for long gaps) | ~$2.30/month stopped | RDS has its own lifecycle (stopped between sessions by `rds-lifecycle.sh`), independent of the cluster. |
| `session` | every session | every session | $0 after destroy | EKS, nodes, NAT, Jenkins, alarms — the expensive part. |

Layers communicate **only through outputs**: `database` and `session` read `foundation`'s outputs (and
`session` reads `database`'s) with `data "terraform_remote_state"`. Nothing is passed by copy/paste.

---

## 3. Directory map

```
terraform/
├── README.md                       procedure (commands to run, Namecheap steps)
├── foundation/
│   ├── versions.tf                 terraform{} block, S3 backend, provider, lab role lookup
│   ├── variables.tf                inputs (network CIDRs, domain, retention, alerting)
│   ├── network.tf                  VPC, 6 subnets, IGW, route tables, S3/DynamoDB gateway endpoints
│   ├── security.tf                 security groups: nodes, RDS, Jenkins
│   ├── storage.tf                  9 ECR repos, backups bucket, DynamoDB audit/incidents
│   ├── certificate.tf              ACM certificate + Namecheap-format validation records
│   ├── alerting.tf                 SNS topic, remediation Lambda
│   ├── lambda/remediation.py       Lambda source code
│   ├── outputs.tf                  values exported to the other layers and scripts
│   └── .terraform.lock.hcl
├── database/
│   ├── main.tf                     RDS PostgreSQL 17 + subnet group + parameter group + password
│   ├── variables.tf
│   ├── outputs.tf
│   └── .terraform.lock.hcl
├── session/
│   ├── versions.tf                 backend, provider, remote states, lab role/profile, locals
│   ├── variables.tf
│   ├── network.tf                  NAT Gateway, EIP, default routes
│   ├── eks.tf                      EKS cluster, access entries, launch template, node group, add-ons
│   ├── jenkins.tf                  Jenkins EC2 instance (the CI/CD of every session)
│   ├── jenkins-user-data.sh.tftpl  boot script of the Jenkins instance (template)
│   ├── monitoring.tf               CloudWatch alarms
│   ├── outputs.tf
│   └── .terraform.lock.hcl
└── environments/
    ├── foundation.tfvars           domain, HTTPS, alerting
    ├── dev.tfvars                  2 nodes, nothing optional
    └── demo.tfvars                 3 nodes, Jenkins, Container Insights, alarms
```

Git-ignored (see `.gitignore`): `**/.terraform/` (downloaded providers), `*.tfstate*` (state — contains
secrets), `*.tfplan`, `terraform/**/.build/` (the Lambda zip). Lock files **are** committed.

---

## 4. Layer 0 — the S3 buckets (`scripts/aws/bootstrap-buckets.sh`, AWS CLI)

The state bucket cannot be created by a layer whose state it stores (chicken and egg), and **no S3 bucket can
be managed by Terraform in the Learner Lab**: the AWS provider's `aws_s3_bucket` resource always reads the
bucket's Object Lock configuration after creating it, and the AWS Academy service control policy explicitly
denies `s3:GetBucketObjectLockConfiguration` (the first lab run failed exactly there). Both persistent buckets
are therefore created by a short AWS CLI script, which never makes that call. The S3 *backend* of Terraform is
not affected: it only reads and writes objects.

### `scripts/aws/bootstrap-buckets.sh`

| Lines | Code | Explanation |
|---|---|---|
| 1–15 | header | What the script creates, why not Terraform, idempotency, and the rule "creating the bucket is mandatory, a refused hardening setting is only a warning". |
| 16 | `set -euo pipefail` | Stop on any unhandled error, undefined variable or failed pipe. |
| 18–21 | `REGION`, retention days, `AWS_PAGER=""` | Region (us-east-1), retention of `backups/` (30 days) and `incidents/` (90 days) — overridable by environment variables; no pager so output is not paused. |
| 23–26 | `ACCOUNT=…`, bucket names, `warnings=0` | Account ID from STS; S3 names are global across all AWS accounts, so the account ID makes them unique and predictable: `aulara-tfstate-<account>`, `aulara-backups-<account>`. |
| 28 | `log()` | Timestamped messages on stderr. |
| 29–33 | `try()` | Runs one AWS command; success → `ok`, refusal → `WARN` with the first 200 characters of the error, and counts it. Used for every setting, so a lab restriction on one setting never leaves the script half-way. |
| 35–44 | `ensure_bucket()` — existence | `head-bucket` succeeds → the bucket exists (e.g. created by the failed Terraform run) and is kept. Otherwise `create-bucket` (in us-east-1 without `LocationConstraint`, which that region rejects) and `wait bucket-exists`. Creation is **not** wrapped in `try`: without the bucket nothing else can work, so a failure stops the script. |
| 45–46 | public access block | The four switches that make public access impossible, whatever ACL or policy someone adds later. |
| 47 | versioning | Every overwrite keeps the previous version: a corrupted state file or an overwritten backup can be recovered. |
| 48–49 | encryption | SSE-S3 (`AES256`, free) at rest. |
| 50–51 | TLS-only policy | One **Deny** statement for any request with `aws:SecureTransport = false`, on the bucket and all objects. State files contain the RDS master password; backups contain user data. |
| 52 | lifecycle | The rules passed as the third argument (below). |
| 53–54 | tags | `Project=aulara`, `Layer`, `ManagedBy=bootstrap-buckets.sh` — find and attribute the buckets. |
| 57–61 | state bucket | Lifecycle `keep-recent-state-versions`: old versions deleted after 30 days, but the 10 most recent always kept; failed multipart uploads cleaned after 1 day. |
| 63–70 | backups bucket | Rule `backups`: `backups/` objects expire after 30 days; `incidents`: after 90 days; old versions of both after 7 days; `multipart`: clean failed uploads. |
| 72–77 | summary | Removes the temporary error file, prints both names, the number of refused settings, and the next command (`terraform init` of foundation with the state bucket). |

Deleting the buckets is deliberately not scripted: losing the state bucket means losing track of every
resource the three layers created.

## 5. Layer 1 — `foundation/`

Everything here is created once and kept. Backend key: `foundation/terraform.tfstate`.

### `foundation/versions.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1–2 | `terraform { required_version = ">= 1.11.0"` | Refuse older CLIs: 1.11 is the first version where the S3 backend's native locking (`use_lockfile`) is GA. |
| 3–6 | `required_providers` | `aws` pinned at 6.72.0; `archive ~> 2.8` (any 2.x ≥ 2.8, below 3.0) to zip the Lambda. |
| 7–8 | comment | Explains the **partial backend configuration**: the bucket name is not hard-coded (it contains the account ID) and is supplied at `init` time. |
| 9 | `backend "s3" {` | State is stored in S3. |
| 10 | `key = "foundation/terraform.tfstate"` | Object path inside the bucket — each layer has its own key, hence its own state. |
| 11 | `region = "us-east-1"` | Region of the bucket. Backend blocks cannot use variables, so it is literal. |
| 12 | `encrypt = true` | Ask S3 to encrypt the state object (in addition to the bucket default). |
| 13 | `use_lockfile = true` | Native S3 locking: Terraform writes `foundation/terraform.tfstate.tflock` while it runs, so two simultaneous applies (you + Jenkins, two CloudShell tabs) cannot corrupt the state. Replaces the old DynamoDB lock table. |
| 17–20 | `provider "aws"` | Region from `var.region`; default tags with `Layer = "foundation"`. |
| 22 | `data "aws_caller_identity" "current"` | Account ID, used in bucket names and the ECR registry output. |
| 24–27 | `data "aws_iam_role" "lab"` | Looks up the **existing** `LabRole`. The Learner Lab forbids creating IAM roles, so the Lambda (and later EKS, nodes, Jenkins) all reuse this role. A data source never modifies it. |

### `foundation/variables.tf`

| Lines | Variable | Explanation |
|---|---|---|
| 1–4 | `region` | Default `us-east-1`. |
| 6–10 | `lab_role_name` | Name of the existing role, default `LabRole`. Variable so a different lab naming would not need code changes. |
| 12 | comment | Section separator (network). |
| 13–16 | `vpc_cidr` | `10.0.0.0/16` = 65 536 addresses, room for the 6 `/24` subnets and future ones. |
| 18–26 | `azs` | Two Availability Zones. The `validation` block rejects anything other than exactly 2 — the subnets use `count = 2` and index this list. AWS requires two AZs for the EKS control plane, the ALB and the DB subnet group; since rev. 7 every workload runs in the session's `workload_az` (us-east-1b) and the other AZ only holds subnets. The description warns that the EKS control plane is not available in zone ID `use1-az3` (zone *names* like `us-east-1a` map to different physical zone IDs per account — check with `aws ec2 describe-availability-zones`). |
| 28–31 | `public_subnet_cidrs` | `10.0.1.0/24`, `10.0.2.0/24` (251 usable IPs each). |
| 33–36 | `app_subnet_cidrs` | `10.0.11.0/24`, `10.0.12.0/24`. With the VPC CNI every **pod** gets a VPC IP from these subnets, hence /24 rather than smaller. |
| 38–41 | `db_subnet_cidrs` | `10.0.21.0/24`, `10.0.22.0/24`. RDS requires a subnet group spanning ≥ 2 AZs even for single-AZ instances. |
| 43–46 | `cluster_name` | `aulara`. Used here only for subnet tags and passed to the session layer via output, so both layers agree on the name. |
| 48 | comment | Section: domain / HTTPS. |
| 49–52 | `domain_name` | **No default** — must be set (in `environments/foundation.tfvars`). The domain bought at Namecheap. |
| 54–62 | `app_subdomain` | Default `app` → the app is `app.<domain>`. Validation forbids empty: the apex (`aulara.study` itself) cannot be a CNAME by DNS rules, and the ALB has no fixed IP, so a subdomain CNAME is the only option without Route 53. |
| 64–68 | `extra_certificate_names` | Additional names (SANs) on the same certificate, e.g. `grafana.<domain>`. Each one needs its own validation CNAME. |
| 70–74 | `enable_https` | `false` skips the certificate entirely (HTTP-only deployments). |
| 76–80 | `wait_for_certificate_validation` | `false` on the first apply (you have not added the CNAMEs yet, waiting would block); set `true` on a second apply to block until ACM reports `ISSUED`. |
| 82 | comment | Section: data / lifecycle. |
| 83–86 | `ecr_keep_tagged_images` | How many tagged images each ECR repo keeps (5). |
| 88–92 | `alert_email` | Optional e-mail subscribed to the alerts topic; empty = no subscription. AWS sends a confirmation mail once; the subscription persists across sessions because the topic is persistent. |
| 94–98 | `remediation_enabled` | Lets the Lambda add a node on a CPU alarm. Off by default; must stay off if the Cluster Autoscaler runs (two controllers fighting over the node count). |
| 100–103 | `remediation_max_nodes` | Hard ceiling for the Lambda (4). |

### `foundation/network.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1–2 | comments | Only free network objects here; the NAT (paid hourly) is in `session`. |
| 4–9 | `aws_vpc.main` | The private network. `enable_dns_support` = VPC resolver on; `enable_dns_hostnames` = instances get DNS names — **both required by EKS** and by RDS endpoint resolution. Tag `Name` is what the console shows. |
| 11–14 | `aws_internet_gateway.main` | The VPC's door to the internet, used by the public subnets (ALB, NAT). Free. |
| 16 | comment | Who lives in the public subnets. |
| 17 | `resource "aws_subnet" "public" {` | |
| 18 | `count = 2` | Two subnets, one per AZ; `count.index` is 0 or 1. |
| 19 | `vpc_id = aws_vpc.main.id` | Reference → also creates the dependency. |
| 20–21 | `cidr_block`, `availability_zone` | Picked from the lists by index. |
| 22 | `map_public_ip_on_launch = false` | Instances launched here do **not** automatically get a public IP; only things that explicitly ask for one (NAT's EIP, the public-nodes fallback) do. |
| 23–28 | `tags` | `Name` = `aulara-public-a` / `-b` (`substr(az, -1, 1)` takes the last character of `us-east-1a`). `Tier` for humans. **`kubernetes.io/role/elb = 1`** tells the AWS Load Balancer Controller "put internet-facing load balancers here" — without it the Ingress cannot get an ALB. `kubernetes.io/cluster/aulara = shared` marks the subnet as usable by that cluster but not owned by it. |
| 31–43 | `aws_subnet.app` | Private subnets for nodes, pods, EKS control-plane network interfaces, Jenkins. No `map_public_ip_on_launch` (defaults to false). Tag `kubernetes.io/role/internal-elb = 1` = where *internal* load balancers would go. |
| 45–52 | `aws_subnet.db` | Isolated subnets for RDS only; no Kubernetes tags (no load balancer should ever land here). |
| 54–57 | `aws_route_table.public` | Route table for the public subnets. |
| 59–63 | `aws_route.public_internet` | `0.0.0.0/0 → internet gateway`: what makes a subnet "public". Separate resource rather than inline route (see the comment at 71). |
| 65–69 | `aws_route_table_association.public` | Attaches both public subnets to that table. |
| 71–72 | comments | **Key design point.** The private route tables have no inline `route {}` blocks. The session layer adds `0.0.0.0/0 → NAT` with its own `aws_route` resources. If the routes were inline here, every `foundation` apply would delete the session's NAT route (it is not in this code) and the session destroy could not remove it cleanly. |
| 73–77 | `aws_route_table.app` | **One per AZ** (`count = 2`), so a NAT per AZ could later be added without redesign. |
| 79–83 | `aws_route_table_association.app` | Subnet app-a → table app-a, app-b → app-b. |
| 85–88 | `aws_route_table.db` | Only the implicit `local` route (10.0.0.0/16): the DB subnets cannot reach the internet at all. |
| 90–94 | `aws_route_table_association.db` | Both DB subnets → that table. |
| 96 | comment | Why gateway endpoints. |
| 97–103 | `aws_vpc_endpoint.s3` | **Gateway endpoint** (free, unlike interface endpoints): adds routes in the listed tables so S3 traffic stays inside AWS. ECR stores image layers in S3, so most of the bytes of an image pull, plus backups to S3, bypass the NAT (NAT charges per GB). `route_table_ids = concat(aws_route_table.app[*].id, [aws_route_table.public.id])` — the `[*]` splat gives the list of both app table IDs, then the public one is appended. |
| 105–111 | `aws_vpc_endpoint.dynamodb` | Same for DynamoDB (audit mirror writes from organization-service, incident records). |

### `foundation/security.tf`

Security groups (SGs) are stateful firewalls attached to network interfaces.

| Lines | Code | Explanation |
|---|---|---|
| 1–2 | comments | Rules are separate resources (`aws_vpc_security_group_ingress_rule`/`egress_rule`), never inline. EKS and the Load Balancer Controller add rules to these groups at runtime; inline rules would make Terraform remove them on the next apply. |
| 4–11 | `aws_security_group.nodes` | Attached to every worker node (and therefore to every pod, since VPC-CNI pods share the node's ENIs/SGs). The comment at 8–9 explains a subtle requirement: the **EKS cluster security group** (created automatically by EKS and also attached to the nodes) already carries the tag `kubernetes.io/cluster/aulara`; the Load Balancer Controller refuses to work when *more than one* SG on an ENI carries that tag. So this group deliberately has only a `Name` tag. |
| 13–18 | `nodes_self` ingress | Source = the group itself, protocol `-1` (all): any node/pod may talk to any other (service-to-service, DNS to CoreDNS, kubelet…). |
| 20–25 | `nodes_all` egress | Nodes may go anywhere outbound (ECR, AWS APIs, Resend e-mail API, public registries), through the NAT. Note: a new SG created by Terraform has **no** egress rule (the provider removes AWS's default allow-all), so this rule is required. |
| 27–32 | `aws_security_group.rds` | For the database. |
| 34–41 | `rds_from_nodes` | Only TCP 5432 and only from members of the nodes SG. Nothing else — not the internet, not Jenkins, not CloudShell — can reach PostgreSQL. (No egress rule: RDS never initiates connections; SGs are stateful so replies are allowed.) |
| 43–48 | `aws_security_group.jenkins` | **No ingress rule at all.** The UI is reached through SSM port forwarding (the SSM agent connects *out* to AWS), GitHub through polling (Jenkins connects *out*). Nothing on the internet can reach the instance. |
| 50–55 | `jenkins_all` egress | Jenkins needs GitHub, ECR, the EKS API and package repositories. |

### `foundation/storage.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1 | comment | These are kept between sessions; cost is cents. |
| 3–6 | `locals { images = [...] }` | The 9 images the pipeline builds: 8 Spring services + the frontend. One list drives repository creation. |
| 8–14 | `aws_ecr_repository.app` | `for_each = toset(local.images)` creates one repository per name (`for_each` needs a set/map; addresses become `aws_ecr_repository.app["user-service"]`, stable even if the list order changes — unlike `count`). Name `aulara-<image>`. `MUTABLE` tags: a tag can be re-pushed (Jenkins rebuilds). `scan_on_push = true`: free basic vulnerability scan. `AES256` encryption at rest. |
| 16–35 | `aws_ecr_lifecycle_policy.app` | `for_each = aws_ecr_repository.app` iterates over the repositories just created (`each.value.name`). Policy JSON: rule 1 deletes **untagged** images (orphan layers from re-pushes) 1 day after push; rule 2 keeps only the newest `ecr_keep_tagged_images` (5) tagged images — ECR charges $0.10/GB-month, a few Spring images are ~300 MB each. |
| 37–40 | comments | The backups bucket is **not** created here: `scripts/aws/bootstrap-buckets.sh` creates and configures it (versioning, encryption, TLS-only, lifecycle), because the lab forbids managing S3 buckets with Terraform (§4). |
| 41–43 | `locals { backups_bucket = "aulara-backups-<account-id>" }` | Its name, computed the same way as in the script; used by the Lambda (`REPORT_BUCKET`) and the `backups_bucket` output (backup/restore/cleanup scripts). |
| 45 | comment | On-demand billing = pay per request ≈ $0 at this volume (no provisioned capacity). |
| 46–61 | `aws_dynamodb_table.audit` | `aulara-audit`, the audit mirror written by organization-service when DynamoDB audit is enabled in the EKS overlay. Partition key `pk` (`ORG#<id>`) and sort key `sk` (`<instant>#<uuid>`) — only key attributes are declared in DynamoDB; others are schemaless. PITR off (cost; the source of truth is PostgreSQL). Encryption on. |
| 63–77 | `aws_dynamodb_table.incidents` | `aulara-incidents`, written by the Lambda (`pk = INCIDENT#<date>`, plus the cooldown item `pk = REMEDIATION`). |

### `foundation/certificate.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1–9 | comments | The flow: apply → read output → add CNAMEs at Namecheap → optional second apply waits for `ISSUED`. The certificate lives here (persistent) so it is validated **once**; ACM renews it automatically while the validation CNAMEs remain. The ALB (session, created by the controller) only references its ARN. |
| 11–13 | `locals { app_fqdn = "${var.app_subdomain}.${var.domain_name}" }` | e.g. `app.aulara.study`. |
| 15 | `resource "aws_acm_certificate" "app" {` | Public TLS certificate from AWS Certificate Manager (free when used by an ALB). |
| 16 | `count = var.enable_https ? 1 : 0` | Optional. |
| 17 | `domain_name = local.app_fqdn` | Primary name. |
| 18 | `subject_alternative_names = var.extra_certificate_names` | Extra names. |
| 19 | `validation_method = "DNS"` | ACM proves you own the domain by asking you to publish a specific CNAME (instead of e-mail). DNS validation is the only one that auto-renews. |
| 20 | `key_algorithm = "RSA_2048"` | Universally compatible key type. |
| 22 | `options { certificate_transparency_logging_preference = "ENABLED" }` | Publish to CT logs — required by browsers for publicly trusted certs. |
| 24 | `lifecycle { create_before_destroy = true }` | If something forces a replacement (e.g. adding a SAN), the new certificate is created first and the old one deleted afterwards. Otherwise Terraform would try to delete a certificate still attached to an ALB and fail. |
| 25 | tag | `aulara-app`. |
| 28 | `resource "aws_acm_certificate_validation" "app" {` | Not a real AWS object: a "waiter" that blocks until the certificate is `ISSUED`. |
| 29 | `count = var.enable_https && var.wait_for_certificate_validation ? 1 : 0` | Exists only on the second apply. |
| 30 | `certificate_arn = aws_acm_certificate.app[0].arn` | Which certificate to wait for. |
| 31 | `validation_record_fqdns = [for o in … : o.resource_record_name]` | The record names ACM must see; a `for` expression turns the set of validation options into a list of names. |
| 32 | `timeouts { create = "60m" }` | Give DNS up to an hour to propagate before failing. |
| 35–37 | comments | Why the next transformation. |
| 38 | `validation_records = var.enable_https ? [ … ] : []` | Builds a list only when HTTPS is enabled (otherwise `aws_acm_certificate.app[0]` would not exist). |
| 39 | `for o in aws_acm_certificate.app[0].domain_validation_options : {` | One element per name on the certificate. |
| 40 | `for_name = o.domain_name` | Which hostname this record validates. |
| 41 | `type = o.resource_record_type` | Always `CNAME`. |
| 42 | `namecheap_host = trimsuffix(trimsuffix(o.resource_record_name, "."), ".${var.domain_name}")` | ACM gives the full name with a trailing dot: `_3f1c….app.aulara.study.`. Namecheap's "Host" field wants it **relative to the domain and without the dot**: the inner `trimsuffix` removes `.`, the outer removes `.aulara.study`, leaving `_3f1c….app`. Pasting the full name would create `_3f1c….app.aulara.study.aulara.study` and validation would never succeed. |
| 43 | `value = trimsuffix(o.resource_record_value, ".")` | The CNAME target (`_xxxx.acm-validations.aws`) without the trailing dot, as Namecheap expects. |

### `foundation/alerting.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1–2 | comments | Topic and Lambda are free when idle → foundation; alarms need a running cluster → session. |
| 4–6 | `aws_sns_topic.alerts` | `aulara-alerts`: pub/sub topic that CloudWatch alarms publish to. |
| 8–13 | `aws_sns_topic_subscription.email` | Created only if `alert_email` is non-empty (`count = … == "" ? 0 : 1`). Sends alarm notifications by e-mail. |
| 15–19 | `data "archive_file" "remediation"` | Zips `lambda/remediation.py` into `.build/remediation.zip` at plan time (`path.module` = this directory). Lambda needs a zip. `.build/` is git-ignored. |
| 21–24 | `aws_cloudwatch_log_group.remediation` | Pre-creates the Lambda's log group with **7-day retention**. If Lambda created it itself, retention would be "never expire". |
| 26–46 | `aws_lambda_function.remediation` | `function_name` `aulara-remediation`; `role = LabRole` (no role creation allowed); `runtime python3.13`; `handler = "remediation.handler"` = file `remediation.py`, function `handler`; `filename` = the zip; `source_code_hash` = the zip's SHA-256, so changing the Python code triggers a redeploy (otherwise Terraform would not notice). 30 s timeout, 128 MB memory (minimum, enough). `environment.variables`: the table name, the bucket, the cluster name, the remediation switch and limits (converted with `tostring` because Lambda env values must be strings), cooldown 30 min. `depends_on` the log group so it exists before the first invocation. |
| 48–54 | `aws_lambda_permission.sns` | Resource-based permission: allows **only** the `aulara-alerts` topic (`source_arn`) of service `sns.amazonaws.com` to invoke the function. |
| 56–60 | `aws_sns_topic_subscription.remediation` | Subscribes the Lambda to the topic: every alarm state change published there invokes it. |

### `foundation/lambda/remediation.py`

Not Terraform but deployed by it.

| Lines | Code | Explanation |
|---|---|---|
| 1–9 | docstring | What it does: always record; optionally scale out by one node, bounded, with cooldown; keep disabled when the Cluster Autoscaler runs. |
| 10–15 | imports | Standard library + `boto3` (AWS SDK, pre-installed in the Lambda runtime — no packaging needed). |
| 17 | `ddb = boto3.resource("dynamodb").Table(os.environ["INCIDENTS_TABLE"])` | Client objects are created at import time, once per container, reused across invocations (faster warm starts). |
| 18–19 | `s3`, `eks` clients | |
| 22–23 | `_now()` | Current time, timezone-aware UTC. |
| 26–42 | `_record(alarm, action)` | Builds the incident item: `pk = INCIDENT#YYYY-MM-DD` (groups a day's incidents), `sk = <ISO time>#<uuid>` (unique, sorted by time), alarm name/state/reason (truncated to 1000 chars)/metric, and the action taken. Writes it to DynamoDB (`put_item`) and a full JSON report (incident + raw alarm) to `s3://<backups>/incidents/YYYY/MM/DD/<sk>.json` (colons replaced, they are awkward in keys), encrypted with SSE-S3. |
| 45–50 | `_cooldown_active()` | Reads the item `REMEDIATION / last-scale-out`; if it exists and is younger than `COOLDOWN_MINUTES`, returns True. Prevents adding a node every minute while the alarm stays red. |
| 53–69 | `_scale_out()` | Lists the cluster's node groups (none → the cluster is down, return a message). Takes the first one, reads its scaling config. `cap = min(MAX_NODES, maxSize)` — never above either bound. Already at cap → stop. Cooldown → stop. Otherwise `update_nodegroup_config` with `desiredSize + 1` (min/max unchanged), stores the time for the cooldown, returns a description. |
| 72–84 | `handler(event, _context)` | SNS delivers a list of `Records`; each `Sns.Message` is the alarm JSON. Default action "recorded only". Remediation only if enabled **and** the new state is `ALARM` (not `OK`) **and** the alarm name contains `node-cpu`. Any exception during remediation is caught and recorded as "remediation failed: …" — the incident is never lost. Returns the count. |

### `foundation/outputs.tf`

Every output is consumed by another layer, a script, or you.

| Lines | Output | Used by |
|---|---|---|
| 1 | `vpc_id` | session (output), `install-cluster-addons.sh` (ALB controller `vpcId`). |
| 2 | `vpc_cidr` | informational. |
| 3 | `azs` | informational. |
| 4 | `public_subnet_ids` (`[*]` splat = list) | session: NAT subnet, public-nodes fallback, Jenkins fallback. |
| 5 | `app_subnet_ids` | session: EKS control plane, nodes, Jenkins. |
| 6 | `db_subnet_ids` | database: subnet group. |
| 7 | `app_route_table_ids` | session: NAT default routes. |
| 8 | `nodes_security_group_id` | session: launch template. |
| 9 | `rds_security_group_id` | database: instance SG. |
| 10 | `jenkins_security_group_id` | session: Jenkins instance. |
| 11 | `cluster_name` | session: cluster name, log-group names, autoscaler tags. |
| 12 | `lab_role_arn` | informational. |
| 14–16 | `ecr_registry` | `<account>.dkr.ecr.us-east-1.amazonaws.com` — `deploy-eks.sh` image prefix, Jenkins `ECR_REGISTRY`. |
| 17 | `ecr_repositories` | map name → URL, built with a `for` expression over the repositories. |
| 18 | `backups_bucket` | the name of the bucket created by `bootstrap-buckets.sh`; backup/restore/cleanup scripts (`S3_BUCKET`). |
| 19–20 | `audit_table`, `incidents_table` | informational / overlay config. |
| 21 | `alerts_topic_arn` | session: alarm actions. |
| 24–27 | `app_domain` | `deploy-eks.sh` (CORS origin, messages). |
| 29–32 | `acm_certificate_arn` | `deploy-eks.sh` → Ingress annotation `certificate-arn`. Empty string when HTTPS is disabled. |
| 34–36 | `acm_certificate_status` | `PENDING_VALIDATION` → `ISSUED`; check before deploying with HTTPS. |
| 38–41 | `namecheap_certificate_validation_records` | the list built in `certificate.tf`. |
| 43–50 | `namecheap_instructions` | A ready-to-read text: `join("\n", concat(header, one line per record, the per-session ALB instruction))`. Print with `terraform output -raw namecheap_instructions`. |

---

## 6. Layer 2 — `database/`

Backend key `database/terraform.tfstate`. Applied once; the instance is then stopped/started by
`scripts/aws/rds-lifecycle.sh` (outside Terraform).

### `database/main.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1–6 | comments | Lifecycle and commands. |
| 7–12 | `terraform { … required_providers` | `aws` 6.72.0 and `random ~> 3.9` (password generation). |
| 13–18 | `backend "s3"` | Own key; same encryption and locking. |
| 21–24 | `provider "aws"` | Default tags `Layer = "database"`. |
| 26–29 | `data "terraform_remote_state" "foundation"` | Reads the foundation state file from the same bucket (`var.state_bucket`, key `foundation/terraform.tfstate`). Gives access to its **outputs** only. |
| 31–33 | `locals { f = …outputs }` | Short alias: `local.f.db_subnet_ids` instead of the long path. |
| 35–38 | `aws_db_subnet_group.main` | `aulara-db-subnets`: tells RDS which subnets it may use (the two isolated DB subnets, 2 AZs — mandatory for RDS even with a Single-AZ instance). |
| 40–51 | `aws_db_parameter_group.pg17` | Custom PostgreSQL settings (family `postgres17`). `rds.force_ssl = 1` → the server refuses unencrypted connections (the apps and db-init use `sslmode=require`). `log_min_duration_statement = 1000` → log queries slower than 1 s (cheap slow-query detection). |
| 53–54 | comments | Who uses the master credentials: only the db-init Job. The value is stored in this layer's state — encrypted, TLS-only bucket. |
| 55–59 | `random_password.master` | 32 random characters including specials; `override_special` limits specials to `!#%*-_=+` because RDS forbids `/`, `@`, `"` and space in master passwords. Generated once, stable across applies (stored in state). |
| 61 | `resource "aws_db_instance" "main" {` | |
| 62 | `identifier = var.db_identifier` | `aulara-db`. Keeping the same identifier after a snapshot-restore keeps the **same endpoint hostname**. |
| 63–64 | `engine = "postgres"`, `engine_version = "17"` | Major version only: RDS picks the latest 17.x minor. |
| 65 | `instance_class` | `db.t4g.small` (2 GiB RAM → ~200 max connections; 9 Hikari pools × 10 + rolling-update surge need that). |
| 66 | `multi_az` | `false`: Single-AZ in every environment (no standby). |
| 71 | `availability_zone = var.db_availability_zone` | `us-east-1b`, the AZ where `aulara-db` already runs and where the session puts the nodes, Jenkins and the NAT (`workload_az`), so nothing crosses AZs. Changing it would **replace** the instance (`lab.sh` refuses a database plan that replaces anything). |
| 68 | `allocated_storage` | 20 GiB (RDS gp3 minimum). |
| 69 | `max_allocated_storage = 0` | Storage autoscaling off — cost cannot grow silently. |
| 70–71 | `storage_type = "gp3"`, `storage_encrypted = true` | Current SSD type; encrypted at rest with the AWS-managed key. |
| 73–75 | `username`, `password`, `manage_master_user_password = null` | Master user `aulara_master` with the random password. Secrets Manager–managed passwords are explicitly not used (paid per secret, and needs IAM the lab restricts). |
| 77 | `db_subnet_group_name` | The group above. |
| 78 | `vpc_security_group_ids` | The RDS SG from foundation (5432 from nodes only). |
| 79 | `parameter_group_name` | The `force_ssl` group. |
| 80 | `publicly_accessible = false` | No public DNS/IP — the instance is reachable only inside the VPC. |
| 81 | `port = 5432` | |
| 83 | `backup_retention_period` | Automated backups kept 1 day (dev). Must be ≥ 1 for snapshots/PITR. |
| 84–85 | `backup_window`, `maintenance_window` | UTC slots outside working sessions; must not overlap. |
| 86 | `auto_minor_version_upgrade = true` | Security patches applied in the maintenance window. |
| 87 | `copy_tags_to_snapshot = true` | Snapshots keep the `Project=aulara` tags (findable, attributable). |
| 88 | `deletion_protection` | Default true: a `terraform destroy` or a console click cannot delete it until this is turned off. |
| 89–90 | `skip_final_snapshot = false`, `final_snapshot_identifier` | If it *is* destroyed by Terraform, a last snapshot `aulara-db-final-terraform` is taken first. |
| 91 | `apply_immediately = true` | Changes (e.g. instance class) apply now instead of waiting for the maintenance window — sessions are short. |
| 92 | `snapshot_identifier = var.restore_snapshot_id == "" ? null : …` | When set, the instance is created **from** that snapshot (after a snapshot-and-delete gap). `null` = attribute omitted = new empty instance. |
| 94–95 | `performance_insights_enabled = false`, `monitoring_interval = 0` | Paid/IAM-dependent extras off (Enhanced Monitoring would need a role we cannot create). |
| 97–100 | `lifecycle { ignore_changes = [snapshot_identifier] }` | After a restore, clearing `restore_snapshot_id` must not make Terraform think the instance needs to be **re-created** (changing `snapshot_identifier` forces replacement). |

### `database/variables.tf`

| Lines | Variable | Explanation |
|---|---|---|
| 1–4 | `region` | |
| 6–9 | `state_bucket` | No default: passed with `-var state_bucket=…` (also needed for the remote-state read). |
| 11–14 | `db_identifier` | `aulara-db`. |
| 16–20 | `db_availability_zone` | `us-east-1b`; must equal the session's `workload_az`. A different value replaces the RDS instance. |
| 22–25 | `rds_instance_class` | `db.t4g.small` with the reason in a comment (`db.t4g.micro` ≈ 87 connections, too few). |
| 27–30 | `rds_allocated_storage` | 20. |
| 32–35 | `rds_backup_retention_days` | 1. |
| 37–40 | `rds_deletion_protection` | true. |
| 42–47 | `restore_snapshot_id` | Empty = no restore. |
| 49–84 | `environment`, `node_count`, `node_max`, `enable_jenkins` (default true, as in session), `enable_container_insights`, `enable_alarms`, `enable_cluster_autoscaler`, `control_plane_log_types`, `network_mode` | **Declared but unused.** The same `environments/dev.tfvars` / `demo.tfvars` file is passed to `database` and `session`; Terraform errors if a tfvars file sets a variable that the root does not declare. Declaring them with defaults lets one environment file serve both layers. |

### `database/outputs.tf`

| Line(s) | Output | Use |
|---|---|---|
| 1 | `db_identifier` | session alarms (`DBInstanceIdentifier`), `rds-lifecycle.sh`. |
| 2 | `db_host` | `deploy-eks.sh` → `POSTGRES_HOST` in the ConfigMap and the db-init Job. `address` = hostname without port. |
| 3 | `db_port` | 5432. |
| 4 | `db_subnet_group` | informational / restore. |
| 5 | `db_security_group_id` | re-exported for convenience. |
| 6 | `master_username` | db-init Secret `rds-master`. |
| 7–10 | `master_password` | `sensitive = true`: hidden in plan/apply output (`(sensitive value)`), still readable explicitly with `terraform output -raw master_password` — which `deploy-eks.sh` does to create the Kubernetes Secret, without printing it. |

---

## 7. Layer 3 — `session/`

Applied at the start of every session (~20 min, mostly EKS), destroyed at the end. Backend key
`session/terraform.tfstate`.

### `session/versions.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1–5 | comments | Content of the layer; the **ALB is not Terraform's**: the AWS Load Balancer Controller owns it (created from the Ingress), and `cleanup.sh` deletes the Ingress before `terraform destroy`. If Terraform also managed it, two owners would fight; if cleanup forgot it, the destroy would fail (the ALB's ENIs would keep the subnets/SGs in use). |
| 6–17 | `terraform {…}` | AWS provider only; S3 backend with the session key. |
| 19–22 | `provider "aws"` | Default tags also carry `Environment = dev|demo`. |
| 24–27 | `data "terraform_remote_state" "foundation"` | Reads foundation outputs. |
| 29–32 | `data "terraform_remote_state" "database"` | Reads database outputs (RDS identifier for alarms). The database must therefore have been applied first. |
| 34–36 | `data "aws_iam_role" "lab"` | LabRole — used as **cluster role and node role**. |
| 38–40 | `data "aws_iam_instance_profile" "lab"` | `LabInstanceProfile` — the EC2 wrapper of LabRole, needed to give Jenkins an identity. |
| 42 | `locals {` | |
| 43–44 | `f`, `db` | Aliases for the two remote states. |
| 45 | `public_nodes = var.network_mode == "public-nodes"` | Boolean used everywhere to switch the fallback mode. |
| 46–48 | `zi = index(local.f.azs, var.workload_az)` | Index of the single workload AZ (us-east-1b → 1) in the foundation AZ list; `index()` fails the plan if `workload_az` is not one of them. Used by the nodes, Jenkins and the NAT. |
| 49–51 | `node_subnets = [public or app subnet [local.zi]]` | **One** subnet, in `workload_az`. Normal: the private app subnet behind the NAT. Fallback (lab refuses NAT): the public subnet, nodes get public IPs for outbound access — still **no inbound rule** in their SG. |

### `session/variables.tf`

| Lines | Variable | Explanation |
|---|---|---|
| 1–4 | `region` | |
| 6–9 | `state_bucket` | required. |
| 11–17 | `environment` | required, validated `dev` or `demo`; used in names, tags, node labels. |
| 19–22 | `lab_role_name` | LabRole. |
| 24–27 | `lab_instance_profile_name` | LabInstanceProfile. |
| 29–37 | `network_mode` | `private-nat` (default) or `public-nodes`, validated. |
| 39–44 | `workload_az` | `us-east-1b`: the single AZ of the EKS nodes, Jenkins and the NAT Gateway — the AZ of RDS, so no traffic crosses AZs. The other AZ only holds the subnets AWS requires (EKS control plane, ALB, DB subnet group). |
| 45 | comment | EKS section. |
| 46–49 | `eks_version` | `1.37`. The comment records that it is in **standard** support (cheap) in the lab account. |
| 51–55 | `endpoint_public_access_cidrs` | Who may reach the public Kubernetes API endpoint. Default everyone, because CloudShell's outgoing IP changes; access still needs valid IAM credentials **and** an access entry. |
| 57–61 | `additional_admin_role_names` | Roles given cluster-admin besides the creator: LabRole (Jenkins and the Lambda run as LabRole). Remove it if the cluster is created *as* LabRole, otherwise the access entry would duplicate the creator's and fail. |
| 63–66 | `control_plane_log_types` | Which control-plane logs go to CloudWatch (`api`, `audit`, `authenticator`, …). Empty in dev (cost). |
| 68–71 | `node_instance_type` | `t3.large` (2 vCPU, 8 GiB, 35 pods with the VPC CNI). |
| 73–75 | `node_count` | required (from tfvars). |
| 77–80 | `node_max` | required; ceiling for autoscaling. |
| 82–85 | `node_disk_gb` | 20 GiB root volume per node (images + logs). |
| 87–91 | `vpc_cni_network_policy` | Turns on NetworkPolicy enforcement in the VPC CNI (adds an eBPF agent). Off by default. |
| 93 | comment | Jenkins section. |
| 94–98 | `enable_jenkins` | Default **true**: Jenkins is the only CI/CD path (build, push to ECR, deploy) in DEV and DEMO. `false` only to debug a session without CI/CD. |
| 100–103 | `jenkins_instance_type` | `t3.medium` (4 GiB + 4 GiB swap; Maven builds are memory-hungry). |
| 105–109 | `jenkins_repo_url` | Repository the Jenkins job polls (private → token in SSM `/aulara/jenkins/github-token`). |
| 111–114 | `jenkins_repo_branch` | `main`. |
| 116 | comment | Optional components. |
| 117–120 | `enable_container_insights` | CloudWatch observability add-on. |
| 122–125 | `enable_alarms` | |
| 127–130 | `enable_cluster_autoscaler` | Only adds the ASG discovery tags here; the autoscaler itself is installed by `install-cluster-addons.sh`. |
| 132–135 | `log_retention_days` | 1 day for session log groups — the cluster is gone after the session anyway. |
| 137–145 | `rds_instance_class` | Declared but unused here, for the same shared-tfvars reason as in `database`. |

### `session/network.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1–4 | comments | One NAT Gateway (cost ~$0.045/h + $0.045/GB), its EIP ($0.005/h), and routes; all destroyed with the session. It sits in `workload_az`, the AZ of the nodes, Jenkins and RDS, so no egress traffic crosses AZs. Documented trade-off: single NAT = single point of failure for outbound traffic, like the rest of the single-AZ workloads; gateway endpoints reduce what goes through it. |
| 6–10 | `aws_eip.nat` | A fixed public IPv4 for the NAT. `count = public_nodes ? 0 : 1` — not needed in the fallback. `domain = "vpc"`. |
| 12–17 | `aws_nat_gateway.main` | In the public subnet of `workload_az` (`public_subnet_ids[local.zi]`, us-east-1b), using the EIP. Lets private instances start outbound connections; nothing can come in. |
| 19–24 | `aws_route.app_default` | `count = 2` (or 0): adds `0.0.0.0/0 → NAT` to **each** private route table created by foundation. This is the separate-route pattern explained in `foundation/network.tf` lines 71–72: destroying the session removes just these two routes and leaves the tables. |

### `session/eks.tf`

| Lines | Code | Explanation |
|---|---|---|
| 1 | `resource "aws_eks_cluster" "main" {` | The managed Kubernetes control plane ($0.10/h). |
| 2 | `name = local.f.cluster_name` | `aulara` — same name the subnet tags announce. |
| 3 | `version = var.eks_version` | 1.37. |
| 4 | `role_arn = LabRole` | The role EKS uses to manage AWS resources for the cluster. |
| 6 | `vpc_config {` | |
| 7–8 | `subnet_ids = local.f.app_subnet_ids` | Where EKS puts the control plane's network interfaces (always private, even in public-nodes mode). Both app subnets: EKS requires two AZs here, even though the nodes use only one. |
| 9 | `endpoint_private_access = true` | Nodes and Jenkins reach the API server through a private address inside the VPC — no NAT needed for that. |
| 10–11 | `endpoint_public_access = true`, `public_access_cidrs` | You (CloudShell, laptop) reach it from outside; authentication still required. |
| 14–17 | `access_config` | `authentication_mode = "API"`: cluster access is managed by **EKS access entries** (AWS API) instead of the old `aws-auth` ConfigMap — declarative and Terraform-friendly. `bootstrap_cluster_creator_admin_permissions = true`: the identity running `apply` becomes cluster admin automatically. |
| 19–20 | `upgrade_policy { support_type = "STANDARD" }` | If 1.37 ever leaves standard support, the cluster is auto-upgraded instead of silently moving to **extended** support at $0.60/h. |
| 22 | `enabled_cluster_log_types` | From the variable. |
| 24 | `depends_on = [aws_route.app_default, aws_cloudwatch_log_group.eks]` | The NAT route must exist before EKS starts (nodes boot later and need outbound access); the log group must exist first so EKS does not create one with infinite retention. |
| 27–30 | `aws_cloudwatch_log_group.eks` | `/aws/eks/aulara/cluster` with 1-day retention — EKS's fixed log-group name. |
| 32–35 | `data "aws_iam_role" "admins"` | `for_each` over `additional_admin_role_names` → reads each role's ARN. |
| 37–41 | `aws_eks_access_entry.admins` | Registers each role as allowed to authenticate to the cluster. |
| 43–50 | `aws_eks_access_policy_association.admins` | Grants those roles the AWS-managed `AmazonEKSClusterAdminPolicy` on the whole cluster (`access_scope.type = "cluster"`, as opposed to some namespaces). `depends_on` the entry: a policy cannot be associated to a non-existent entry. |
| 52 | comment | Worker nodes. |
| 53–54 | `aws_launch_template.nodes`, `name_prefix` | EC2 launch settings used by the node group. `name_prefix` lets Terraform generate a unique name. |
| 56–60 | `metadata_options` | `http_tokens = "required"` → only IMDSv2 (session-token protected; blocks SSRF-style credential theft). `http_put_response_hop_limit = 2` → the token response survives **one extra network hop**, i.e. from inside a pod's network namespace. Pods such as the Load Balancer Controller, the EBS CSI driver and organization-service's DynamoDB mirror get AWS credentials from the node role through IMDS, because IRSA/Pod Identity need IAM role creation the lab forbids. With hop limit 1 they would get no credentials. |
| 62–70 | `block_device_mappings` | Root volume `/dev/xvda`: `node_disk_gb` GiB, gp3, encrypted, deleted with the instance. |
| 72–77 | `network_interfaces` | `associate_public_ip_address = local.public_nodes` (true only in fallback). `security_groups` = **the EKS-created cluster SG** (read from the cluster: `vpc_config[0].cluster_security_group_id`) **plus** our nodes SG. As soon as a launch template specifies SGs, EKS no longer adds its own cluster SG automatically — without it the control plane could not talk to the kubelets. |
| 79–86 | `tag_specifications` | Tags applied to the instances (`Name = aulara-node`) and their volumes (provider `default_tags` do not propagate to instances launched by an Auto Scaling group, so they are repeated here). |
| 89 | `resource "aws_eks_node_group" "main" {` | EKS **managed** node group: an Auto Scaling group whose nodes EKS joins, drains and updates for us. |
| 90–92 | `cluster_name`, `node_group_name`, `node_role_arn` | `aulara-dev`/`aulara-demo`; nodes run as LabRole (needs the worker, CNI, ECR-read permissions — LabRole has them). |
| 93 | `subnet_ids = local.node_subnets` | The one app subnet of `workload_az` (or its public subnet in fallback): every node runs in us-east-1b. |
| 94 | `ami_type = "AL2023_x86_64_STANDARD"` | Amazon Linux 2023 EKS-optimised AMI, chosen by EKS for the cluster version — no AMI ID to maintain. |
| 95 | `capacity_type = "ON_DEMAND"` | Not Spot: a Spot reclaim during a demo would be bad. |
| 96 | `instance_types` | `[t3.large]`. |
| 98–102 | `scaling_config` | Desired = min = `node_count`; max = `max(node_count, node_max)` (the `max()` guards against a tfvars where node_max < node_count). |
| 104 | `update_config { max_unavailable = 1 }` | During a node-group update, replace one node at a time. |
| 106–109 | `launch_template { id, version = latest_version }` | Use our template; any template change bumps `latest_version`, which triggers a rolling node replacement. |
| 111 | `labels` | Kubernetes node label `aulara/environment=dev|demo` (usable in nodeSelectors). |
| 113–119 | `tags = merge(…)` | Always `Name`; **plus**, when `enable_cluster_autoscaler`, the two tags the Cluster Autoscaler's auto-discovery looks for on the ASG. `merge` with `{}` = add nothing. |
| 121–122 | `lifecycle { ignore_changes = [scaling_config[0].desired_size] }` | The autoscaler or the Lambda may change the desired size during a session; without this, the next `apply` would reset it. |
| 124 | `depends_on = [aws_route.app_default, aws_eks_access_policy_association.admins]` | Nodes need outbound access to bootstrap; access entries first so admin roles are ready when workloads appear. |
| 127 | comment | Managed add-ons at the default version EKS recommends for 1.37 (no `addon_version` → nothing to bump by hand). |
| 128–133 | `aws_eks_addon.vpc_cni` | The network plugin (pods get VPC IPs). `resolve_conflicts_on_create = "OVERWRITE"`: EKS installs a self-managed copy at cluster creation; the managed add-on takes it over instead of failing. `configuration_values` = JSON enabling network policies when requested, else `null` (attribute omitted). No `depends_on` the nodes: the CNI must be there **for** nodes to become Ready. |
| 135–139 | `kube_proxy` | Implements Services (iptables rules on each node). |
| 141–146 | `coredns` | Cluster DNS (`user-service.aulara.svc.cluster.local`). `depends_on` the node group: CoreDNS pods need nodes to run on, otherwise the add-on stays "degraded" and the apply times out. |
| 148–153 | `ebs_csi` | Creates EBS volumes for PersistentVolumeClaims (MongoDB, Redis, RabbitMQ data, Prometheus). Uses the node role via IMDS (no IRSA). |
| 155–160 | `metrics_server` | Supplies CPU/memory metrics to the HorizontalPodAutoscalers and `kubectl top`. |
| 162–168 | `cloudwatch` (optional) | `amazon-cloudwatch-observability` = Container Insights + Fluent Bit log shipping, demo only. |
| 170–174 | `aws_cloudwatch_log_group.container_insights` | Pre-creates the four Container Insights log groups (`application`, `dataplane`, `host`, `performance`) with 1-day retention; otherwise the agent creates them with "never expire". `for_each` over an empty set when disabled. |

### `session/jenkins.tf`

Jenkins is the **only CI/CD path** (build, test, scan, push of the nine images to ECR, deployment to EKS) in
DEV and DEMO, and it is session-scoped: created by every `apply`, destroyed by every `destroy`.

| Lines | Code | Explanation |
|---|---|---|
| 1–11 | comments | Role, lifecycle, how to reach the UI (SSM port forwarding → `http://localhost:8080`), login (`admin`, password in SSM `/aulara/jenkins/admin-password`), GitHub access (polling with the token in SSM `/aulara/jenkins/github-token`), AWS access (instance profile, no keys). The controller is configured as code from `jenkins/casc/aulara.yaml`; its first poll starts the build that deploys the session. |
| 13–21 | `data "aws_ami" "al2023"` | Finds the newest Amazon-owned AMI matching `al2023-ami-2023.*-x86_64`. Only read when Jenkins is enabled (`count`). |
| 23–24 | `aws_instance.jenkins`, `count` | One instance when `enable_jenkins` (true in both environments). |
| 25–26 | `ami`, `instance_type` | |
| 27 | `subnet_id` | Private app subnet of `workload_az` (`[local.zi]`, us-east-1b), or its public subnet in fallback. |
| 28 | `vpc_security_group_ids` | The Jenkins SG — no ingress. |
| 29 | `iam_instance_profile` | LabInstanceProfile → credentials for ECR push, reading the Terraform state objects in S3, reading/creating the SSM parameters, `aws eks update-kubeconfig`, and SSM agent registration. |
| 31 | `associate_public_ip_address = local.public_nodes` | Public IP only in fallback (needed for outbound without NAT). |
| 33–36 | `metadata_options` | IMDSv2 only; hop limit 2 so the **Jenkins container** (one hop beyond the host) can obtain the instance credentials. |
| 38–43 | `root_block_device` | 40 GiB gp3 encrypted: Docker images of 9 services + Maven cache need room. |
| 45 | `user_data_replace_on_change = true` | User data only runs at first boot; if the script changes, re-create the instance instead of silently keeping the old setup. |
| 46–56 | `user_data = templatefile(…, {…})` | Renders `jenkins-user-data.sh.tftpl` with: the plugin list (`jenkins/plugins.txt`) and the configuration-as-code file (`jenkins/casc/aulara.yaml`), both read with `file()` relative to this module; the cluster name, region and environment; the ECR registry (foundation output); the state bucket (so the pipeline can read the Terraform outputs from S3); the repository URL and branch. No secret is passed here — user data is readable by anyone allowed to describe the instance. |
| 58 | tag | `aulara-jenkins`. |
| 59 | `depends_on = [aws_route.app_default]` | The boot script downloads packages: NAT route first. |

### `session/jenkins-user-data.sh.tftpl`

A shell script run as root by cloud-init on first boot. It is a Terraform **template**: `${x}` is replaced by
Terraform; `$${x}` produces a literal `${x}` for the shell. Values inserted by Terraform (such as the
configuration-as-code file, which contains `${ADMIN_PASSWORD}`-style placeholders for Jenkins) are **not**
re-interpreted, so those placeholders reach Jenkins unchanged.

| Lines | Code | Explanation |
|---|---|---|
| 1 | `#!/bin/bash` | Interpreter. |
| 2–3 | comments | The `$` vs `$$` rule. |
| 4 | `set -euxo pipefail` | Stop on any error, on undefined variables, print each command to the log (`/var/log/cloud-init-output.log`), fail a pipeline if any part fails. |
| 5 | `dnf install -y docker git` | AL2023 package manager. |
| 6 | `systemctl enable --now docker` | Start Docker now and at every boot. |
| 7 | `fallocate … swapon` | 4 GiB swap file — a t3.medium has 4 GiB RAM; Maven + Docker builds can exceed it. |
| 9 | `mkdir -p …/casc …/secrets && cd …` | Build context, configuration directory, secrets directory. |
| 10–12 | `cat > plugins.txt <<'PLUGINS' ${plugins} PLUGINS` | Writes the plugin list Terraform injected (now including `configuration-as-code` and `job-dsl`). The quoted heredoc delimiter stops the shell from expanding anything inside. |
| 13–15 | `cat > casc/aulara.yaml <<'CASC' ${casc} CASC` | Writes the configuration-as-code file, placeholders intact. |
| 17 | comment | Secrets section: never echoed. |
| 18 | `{ set +x; } 2>/dev/null` | Turns command tracing **off** so no secret value is written to the cloud-init log. |
| 19 | `ssm_get()` | Helper: read one SecureString parameter (decrypted) with the instance role. |
| 20–25 | admin password | Read `/aulara/jenkins/admin-password`; if it does not exist (first boot ever), generate a random 24-character password with `openssl` and store it in SSM, so every later session reuses it. |
| 26–27 | GitHub token | Read `/aulara/jenkins/github-token` (the repository is private); warn in the log if it is missing (the first build will then fail to clone until the token is added). |
| 28–29 | `printf … > secrets/…` | Write both values to files (no trailing newline) that Jenkins reads as `/run/secrets/<NAME>`. |
| 30 | `unset …` | Remove them from the shell environment. |
| 31 | `chown -R 1000:1000 … chmod 700/600` | Only the `jenkins` user of the container (uid 1000) can read them. |
| 32 | `set -x` | Tracing back on. |
| 34–35 | comments | Toolchain needed by the Jenkinsfile; no setup wizard (configured as code). |
| 36 | `cat > Dockerfile <<'DOCKERFILE'` | Writes the image definition. |
| 37 | `FROM jenkins/jenkins:lts-jdk21` | Official Jenkins LTS (the controller itself runs on JDK 21). |
| 38 | `USER root` | Install packages. |
| 39 | `apt-get install … docker.io … jq dnsutils` | Docker CLI (talks to the host daemon through the mounted socket), download/crypto tools, `jq` (reads Terraform outputs from the S3 state and SSM JSON in `deploy-eks.sh`), `dnsutils` (`nslookup` in `show-endpoint.sh`). |
| 40–41 | Adoptium key + repo | Trusted repository for Temurin JDKs. |
| 42 | NodeSource setup | Repository for Node.js 22 (frontend build). |
| 43 | `apt-get install temurin-25-jdk nodejs` | JDK 25 for the Maven build, Node 22. Builds use it through `JAVA_HOME`, set as a global variable by the configuration-as-code file. |
| 44 | Trivy install script | Vulnerability scanner used by the pipeline. |
| 45–46 | gitleaks | Asks the GitHub API for the latest release tag, then downloads and extracts the binary. `$${GL}` / `$${GL#v}` are escaped so Terraform leaves them to the shell. |
| 47–48 | kubectl | Latest stable version (Deploy/Rollback stages). |
| 49 | AWS CLI v2 | ECR login, `describe-images`, `eks wait`/`update-kubeconfig`, S3 state read, SSM. |
| 50 | `rm -rf …` | Shrink the image. |
| 51 | `ENV JAVA_HOME_25=…` | Path of JDK 25. |
| 52 | `USER jenkins` | Run Jenkins unprivileged. |
| 53–54 | plugins | Copy the list and install the plugins at build time. |
| 55 | `DOCKERFILE` | End of heredoc. |
| 57 | `docker build -t aulara-jenkins:ec2 .` | Build the image on the instance. |
| 58 | `docker volume create jenkins_home` | Jobs/builds persist across container restarts (not across sessions — the instance is destroyed; the configuration is re-created from code). |
| 59 | comment | Why 127.0.0.1. |
| 60 | `docker run -d --name jenkins --restart unless-stopped` | Background container, restarted after crashes/reboots. |
| 61 | `-p 127.0.0.1:8080:8080` | Port published **only on loopback**: reachable only from the instance itself, i.e. through SSM port forwarding. |
| 62 | `-v jenkins_home:/var/jenkins_home` | Persistent home. |
| 63 | `-v …/casc:/var/jenkins_casc:ro` | Configuration-as-code file, read-only. |
| 64 | `-v …/secrets:/run/secrets:ro` | Secret files; the configuration-as-code plugin resolves `${ADMIN_PASSWORD}` / `${GITHUB_TOKEN}` from `/run/secrets/`. |
| 65 | `-v /var/run/docker.sock:…` | Lets pipeline steps build images with the host Docker daemon. |
| 66 | `--group-add …` | Adds the host's `docker` group ID to the container user so it may use the socket. |
| 67 | `-e JAVA_OPTS=-Djenkins.install.runSetupWizard=false` | No setup wizard: security is configured by code. |
| 68 | `-e CASC_JENKINS_CONFIG=…` | Where the configuration-as-code plugin finds its file. |
| 69–71 | `-e AWS_REGION … EKS_CLUSTER … AULARA_ENV … ECR_REGISTRY … STATE_BUCKET … REPO_URL … REPO_BRANCH` | Terraform-injected values (single `$`): used by the configuration-as-code file (job URL/branch, global variables) and by the Jenkinsfile (`AULARA_ENV` switches it to session mode: push and deploy always on). |
| 72 | image name | |

### `jenkins/casc/aulara.yaml` (deployed by the Jenkins user data)

| Block | Explanation |
|---|---|
| `jenkins.systemMessage`, `numExecutors: 1` | Banner; one build at a time (t3.medium). |
| `securityRealm.local` | Jenkins' own user database with a single user `admin`, password `${ADMIN_PASSWORD}` (from `/run/secrets/ADMIN_PASSWORD`); sign-up disabled. |
| `authorizationStrategy.loggedInUsersCanDoAnything` | Anonymous users see nothing (`allowAnonymousRead: false`). |
| `globalNodeProperties.envVars` | `AULARA_ENV`, `ECR_REGISTRY`, `STATE_BUCKET` for every build, and `JAVA_HOME` = JDK 25 so `./mvnw` compiles with Java 25. |
| `unclassified.location.url` | Jenkins' own URL (as seen through the port forward). |
| `credentials` | `usernamePassword` credential `github` with the token from `/run/secrets/GITHUB_TOKEN` (`${GITHUB_TOKEN:-}` = empty if missing). |
| `jobs` (Job DSL) | Pipeline job `aulara`: SCM polling `H/2 * * * *` (outbound only — a private Jenkins cannot receive webhooks); Git remote `${REPO_URL}` with credential `github`, branch `${REPO_BRANCH}`, script `Jenkinsfile`, lightweight checkout. The first poll of a new job finds no previous build and starts one — the session's initial deployment. |

### `session/monitoring.tf`

All three alarms exist only with `enable_alarms = true` (demo) and publish to the foundation topic.

| Lines | Code | Explanation |
|---|---|---|
| 1–2 | comments | Alarm → SNS → Lambda chain. |
| 4–19 | `node_cpu` | Name contains `node-cpu` (the Lambda's trigger condition). EC2 `CPUUtilization` averaged over the node group's Auto Scaling group — the ASG name is read from the node group: `aws_eks_node_group.main.resources[0].autoscaling_groups[0].name`. `period 60` × `evaluation_periods 3` → above 75 % for 3 consecutive minutes. `treat_missing_data = notBreaching`: no data (cluster starting/stopping) is not an alarm. `alarm_actions` **and** `ok_actions` → the Lambda also records the return to normal. |
| 21–35 | `rds_cpu` | RDS CPU > 80 % for 5 minutes. Dimension = the DB identifier from the database layer. |
| 37–51 | `rds_connections` | Max connections > 150 for 3 minutes — early warning before the ~200 limit of db.t4g.small (pool exhaustion, connection leak). |

### `session/outputs.tf`

| Line(s) | Output | Explanation |
|---|---|---|
| 1 | `cluster_name` | |
| 2 | `cluster_endpoint` | API server URL. |
| 3–5 | `kubeconfig_command` | The exact command to configure `kubectl`; the README runs it with `$(terraform output -raw kubeconfig_command)`. |
| 6 | `node_group` | `aulara-dev`/`aulara-demo`. |
| 7 | `nat_public_ip` | The NAT's EIP (e.g. to allow-list at a third party), empty in fallback. |
| 8 | `network_mode` | |
| 9 | `vpc_id` | Re-exported so `install-cluster-addons.sh` only needs the session outputs. |
| 10 | `jenkins_instance_id` | |
| 11–13 | `jenkins_ui_command` | Ready-to-paste SSM port-forwarding command, or a message when Jenkins is disabled. The escaped `\"` produce the JSON quotes the AWS CLI expects. |
| 14–16 | `jenkins_admin_password_command` | Command that prints the Jenkins `admin` password from SSM (generated at the first boot). |

---

## 8. `environments/*.tfvars`

A `.tfvars` file is just `name = value` assignments, passed with `-var-file=…`.

### `foundation.tfvars` (foundation layer only)

| Line | Setting | Meaning |
|---|---|---|
| 1 | comment | |
| 2 | `domain_name = "aulara.study"` | **Confirm this is your Namecheap domain.** |
| 3 | `app_subdomain = "app"` | URL `https://app.aulara.study`. |
| 4 | `enable_https = true` | Create the certificate. |
| 5 | `# extra_certificate_names` | Example to uncomment for more hostnames. |
| 6 | `# wait_for_certificate_validation` | Uncomment (or pass `-var`) on the second apply. |
| 7 | `alert_email = ""` | No e-mail subscription. |
| 8 | `remediation_enabled = false` | Lambda records only. |

### `dev.tfvars` / `demo.tfvars` (database **and** session layers)

| Setting | dev | demo | Effect |
|---|---|---|---|
| `environment` | dev | demo | names, tags, node label |
| `node_count` | 2 | 3 | nodes at start (min size) |
| `node_max` | 2 | 4 | autoscaling ceiling |
| `enable_jenkins` | **true** | **true** | Jenkins EC2 — the only CI/CD path (builds, pushes to ECR, deploys) |
| `enable_container_insights` | false | true | CloudWatch add-on + log groups |
| `enable_alarms` | false | true | 3 CloudWatch alarms |
| `enable_cluster_autoscaler` | false | false | ASG discovery tags (autoscaler optional) |
| `control_plane_log_types` | `[]` | `["api","audit"]` | EKS control-plane logs |
| `network_mode` | private-nat | private-nat | fallback switch |
| `rds_instance_class` | db.t4g.small | db.t4g.small | used by `database` |

The header comments give the cost targets and estimates (dev ≤ $2.50, ≈ $2.10 with Jenkins; demo ≤ $5, ≈ $3.15 per 4-hour session).

---

## 9. Lock files `.terraform.lock.hcl`

Generated by `terraform init`, one per root, **committed**. Each `provider "registry.terraform.io/hashicorp/…"`
block records the exact version selected (`version = "6.72.0"`), the constraint from the code
(`constraints`), and checksums (`hashes`): `h1:` (hash of the unpacked package) and `zh:` (hashes of the
official zip for each platform). On another machine (CloudShell), `init` downloads the same version and
refuses a package whose checksum differs — protection against a tampered or different provider. Do not edit by
hand; to upgrade, change the version in `required_providers` and run `terraform init -upgrade`.

---

## 10. What is deliberately *not* in Terraform

| Thing | Where instead | Why |
|---|---|---|
| ALB, target groups, listeners | AWS Load Balancer Controller from the Kubernetes Ingress (`deploy/k8s/components/eks/ingress.yaml`) | Kubernetes-native; targets follow pods automatically. One owner. |
| Namecheap DNS records | You, by hand | No Route 53 (cost), no Namecheap API credentials. |
| Helm releases (LBC, Prometheus, autoscaler) | `scripts/aws/install-cluster-addons.sh` | Avoids the Helm/Kubernetes providers depending on a cluster created in the same apply. |
| Application manifests, secrets | Jenkins → `scripts/aws/deploy-eks.sh` + kustomize overlays | Secrets come from SSM Parameter Store, never from git or Terraform state. |
| RDS stop/start/snapshot | `scripts/aws/rds-lifecycle.sh` | Stop/start is not a Terraform concept. |
| IAM roles | none (LabRole reused) | Learner Lab forbids creating roles. |

---

## 11. Order of operations and dependency graph

```
bootstrap-buckets.sh (AWS CLI) ──► S3 state + backups buckets
        │
        ▼
foundation ──outputs──► database ──outputs──┐
        │                                   ▼
        └────────────outputs──────────────► session ──► (scripts) add-ons ► deploy ► ALB ► Namecheap CNAME
```

Destroy order at the end of a session: Ingress/ALB (cleanup.sh) → namespaces (EBS volumes) →
`terraform destroy` on `session` → RDS stop. `foundation`, `database` and the two buckets stay.

Inside `session`, Terraform's own order: NAT EIP → NAT → routes → log group → EKS cluster → access entries →
vpc-cni/kube-proxy add-ons + launch template → node group → coredns/ebs-csi/metrics-server/cloudwatch add-ons
→ alarms; Jenkins in parallel after the routes. Jenkins' first build then waits for the cluster and the ALB
controller (installed by `install-cluster-addons.sh`) before deploying.

---

## 12. Glossary of functions and meta-arguments used

| Item | Example | Meaning |
|---|---|---|
| `count` | `count = var.x ? 1 : 0` | N copies; addressed `res[0]`. |
| `for_each` | `for_each = toset(local.images)` | One copy per key; addressed `res["key"]`. |
| `each.key` / `each.value` | `"aulara-${each.key}"` | Current element in `for_each`. |
| `count.index` | `var.azs[count.index]` | Current index in `count`. |
| splat `[*]` | `aws_subnet.app[*].id` | List of an attribute over all copies. |
| `for` expression | `[for o in X : o.name]`, `{for k, r in M : k => r.url}` | Build lists/maps. |
| conditional | `cond ? a : b` | Ternary. |
| `toset()` | | List → set (for `for_each`). |
| `tostring()` | | Number/bool → string (Lambda env). |
| `jsonencode()` | | HCL value → JSON string (policies, add-on config). |
| `concat()` | | Join lists. |
| `merge()` | | Join maps. |
| `join()` | | List of strings → one string. |
| `max()`, `min()` | | Numbers. |
| `substr(s, -1, 1)` | | Last character. |
| `trimsuffix(s, x)` | | Remove `x` from the end of `s` if present. |
| `contains(list, v)` | | Used in validations. |
| `length()` | | Used in validations. |
| `file(path)` | | File content as string. |
| `templatefile(path, vars)` | | Render a template. |
| `path.module` | | Directory of the current module. |
| `${…}` interpolation | `"aulara-${var.x}"` | Insert a value in a string. |
| `depends_on` | | Explicit ordering. |
| `lifecycle.ignore_changes` | node desired size, RDS snapshot id | Do not revert drift on these attributes. |
| `lifecycle.create_before_destroy` | ACM certificate | Replace without downtime. |
| `sensitive = true` | master password | Hide in CLI output (still in state). |
| `validation {}` | `azs`, `environment`, `network_mode`, `app_subdomain` | Reject bad inputs at plan time. |
| `default_tags` | providers | Tags on every resource. |
| `terraform_remote_state` | database, session | Read another root's outputs. |

---

## 13. Known limits and things to verify in the lab

- **Domain**: `domain_name` in `foundation.tfvars` is an assumption until you confirm it.
- **LabRole permissions** are decided by AWS Academy: EKS cluster/node role, ALB creation by the controller,
  EBS CSI, Lambda, `eks:UpdateNodegroupConfig` for remediation — all to be confirmed in the first session.
- **NAT Gateway** may be refused → `network_mode = "public-nodes"`.
- **Add-on availability** for 1.37 (`metrics-server`, `amazon-cloudwatch-observability`) to confirm; if one
  is missing, set its flag off or install it with Helm.
- **Single AZ** (rev. 7): the nodes, Jenkins, the NAT and RDS all run in us-east-1b; an AZ-b outage stops the application (accepted for cost).
- **State contains secrets** (RDS master password): protected by encryption, TLS-only policy and IAM; never
  copy state files elsewhere.
- **Access entry duplicate**: if you run Terraform *as* LabRole, remove `LabRole` from
  `additional_admin_role_names`.
- **Jenkins secrets in SSM**: `/aulara/jenkins/github-token` and `/aulara/<env>/AULARA_*` must be created once
  (see `terraform/README.md`); `LabRole` must allow `ssm:GetParameter*`/`PutParameter` — to confirm in the lab.
- **Jenkins boot script** downloads "latest" gitleaks/kubectl/trivy: convenient, but not reproducible —
  pin versions if a build breaks after an upstream release.
- **`ignore_changes` on desired size**: the node group is created fresh every session, so `node_count` in the
  tfvars is what each session starts with. Within a session, a re-apply does not undo scaling done by the
  autoscaler or the Lambda; to change the size mid-session, use `aws eks update-nodegroup-config` (or the
  console) rather than editing `node_count`.
