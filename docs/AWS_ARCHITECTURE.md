# Aulara on AWS — Architecture, capacity, security and FinOps plan (revision 2)

> Target: **Amazon EKS** on **AWS Academy Learner Lab**, region `us-east-1`, total credit **$50**, sessions of
> ~4 hours. This revision replaces the first design (public worker nodes, NLB, two Terraform roots).
>
> **This is a planning document.** No Terraform exists in the repository yet, no AWS resource has been created,
> and nothing in this revision has run on AWS. Every figure marked *estimate* must be confirmed during the first
> lab sessions.

## Status legend

| Mark | Meaning |
|---|---|
| ✅ **Validated** | Implemented in the repository **and** verified at runtime (locally on kind / Docker Compose, or by a read-only lab probe) |
| 🟦 **Existing** | Implemented in the repository, **not yet** run on AWS |
| 📝 **Planned** | Design decision only — not implemented |
| ⚠️ **Verify in lab** | Depends on an AWS Academy permission or behaviour that has not been confirmed |

**Lab facts already confirmed (✅ read-only CloudShell probes):** identity `voclabs` (account `637423465079`),
`LabRole` and `LabInstanceProfile` exist, EKS **1.37** in standard support, `aws-ebs-csi-driver v1.68.1-eksbuild.1`
available for 1.37, `t3.small/medium/large` launchable (dry run), AZs `us-east-1a`–`f` visible, ECR / S3 /
DynamoDB / CloudWatch reachable.

**Not confirmed:** permissions for the AWS Load Balancer Controller, NAT Gateway, Multi-AZ RDS, ACM, Route 53, SSM
Parameter Store, Container Insights, Cluster Autoscaler, CloudShell VPC environments, AWS Budgets.

---

## 0. Summary of changes from revision 1 (and why)

| # | Revision 1 | Revision 2 | Reason |
|---|---|---|---|
| 1 | VPC created and destroyed each session; RDS kept | **Persistent VPC** (foundation) — RDS lives in it | A persistent RDS cannot sit in a VPC that is destroyed every session (lifecycle contradiction) |
| 2 | 2 public subnets, nodes with public IPs, no NAT | **6 subnets**: public / private-app / isolated-DB × 2 AZs; nodes private; **one temporary NAT** | Nodes no longer internet-addressable; database tier has no internet route |
| 3 | NLB from a `type: LoadBalancer` Service | **ALB** via AWS Load Balancer Controller + `Ingress` (IP targets); NLB kept as fallback | Layer-7 path routing (`/api` → gateway), health checks per target, HTTPS termination |
| 4 | 2 Terraform roots + DynamoDB lock table | **bootstrap + 3 roots** (foundation / database / session), **S3 native locking** | Independent lifecycles; DynamoDB locking is deprecated in recent Terraform |
| 5 | `postgres` ExternalName Service → RDS | **Use the real RDS hostname**; no ExternalName | TLS hostname verification fails against an alias |
| 6 | "2 replicas of critical services" (demo) | 2 replicas only where **safe**: frontend, gateway, user-service | organization / session / subscription run unlocked `@Scheduled` jobs → duplicates if replicated |
| 7 | ~30 / ~42 pods | **~31 / ~48 pods** (recount incl. ALB controller, CloudWatch, HA replicas) | See §8 |
| 8 | Jenkins t3.small | **t3.medium** (private subnet, no inbound port) | Maven + Testcontainers + 9 image builds do not fit in 2 GiB |

---

## 1. Environments — one codebase, three targets

| | LOCAL | DEV (training) | DEMO (final presentation) |
|---|---|---|---|
| Cost | $0 | **target ≤ $2.50 / 4 h** (estimate ≈ $1.80) | **target ≤ $5.00 / 4 h** (estimate ≈ $3.10) |
| Runtime | Docker Compose ✅ and kind ✅ | EKS 1.37 | EKS 1.37 |
| Worker nodes | 1 kind node (Docker Desktop 7.6 GB) | 2 × t3.large, 2 AZs | 3 × t3.large, 2 AZs (2 + 1) |
| PostgreSQL | pod (`postgres-0`) / compose container | RDS **Single-AZ** | RDS **Multi-AZ** ⚠️ if permitted |
| Ingress | `kubectl port-forward` / nginx | ALB (HTTP; HTTPS optional) | ALB with **HTTPS** (ACM + own domain) ⚠️ |
| Replicas | 1 each | 1 each; gateway HPA 1–5 | frontend 2, gateway 2 (HPA 2–5), user-service 2, others 1 |
| Monitoring | Prometheus + Grafana ✅ | Prometheus + Grafana, basic CloudWatch | + Container Insights, alarms, SNS → Lambda → DynamoDB + S3 |
| Jenkins | local container (`jenkins/`) ✅ lint | only in sessions that test CI | running for the whole presentation |
| Cluster Autoscaler | – | off | optional, **max 4 nodes** ⚠️ |

Single Terraform code base; the environment is selected by `environments/dev.tfvars` or `environments/demo.tfvars`
(📝 planned). Expensive or uncertain parts are **feature flags**: `enable_jenkins`, `enable_container_insights`,
`enable_alerting`, `enable_https`, `enable_cluster_autoscaler`, `rds_multi_az`, `network_mode`
(`private-nat` | `public-nodes` fallback), `ingress_mode` (`alb` | `nlb` fallback).

The $2.50 / $5.00 figures are **spending targets, not limits**: AWS does not stop resources when a target is
reached, and Academy billing data appears with several hours of delay. Do not spend the margin "because it is
there".

**LOCAL stays unchanged:** `docker compose up` keeps Config Server + Eureka; kind keeps the in-cluster
`postgres-0`, DynamoDB Local and nginx `/api` proxying. EKS differences live only in a future
`deploy/k8s/overlays/eks` overlay (📝).

---

## 2. Network architecture

### 2.1 Topology (📝 planned)

```mermaid
flowchart TB
  internet((Internet))
  subgraph VPC["VPC 10.0.0.0/16 — persistent (foundation)"]
    igw[Internet Gateway]
    subgraph AZa["us-east-1a"]
      pubA["Public A 10.0.1.0/24<br/>ALB node · NAT Gateway (session)"]
      appA["Private app A 10.0.11.0/24<br/>EKS nodes · pods · Jenkins"]
      dbA["Isolated DB A 10.0.21.0/24<br/>RDS primary"]
    end
    subgraph AZb["us-east-1b"]
      pubB["Public B 10.0.2.0/24<br/>ALB node"]
      appB["Private app B 10.0.12.0/24<br/>EKS nodes · pods"]
      dbB["Isolated DB B 10.0.22.0/24<br/>RDS standby (demo)"]
    end
    s3ep["S3 gateway endpoint (free)"]
    ddbep["DynamoDB gateway endpoint (free)"]
  end
  internet --> igw --> pubA & pubB
  appA & appB -- "0.0.0.0/0 via NAT (session only)" --> pubA
  appA & appB --> s3ep & ddbep
  appA & appB -- "5432" --> dbA
```

| Subnet | CIDR | Usable IPs | Route table | Hosts |
|---|---|---|---|---|
| Public A / B | 10.0.1.0/24, 10.0.2.0/24 | 251 each | `0.0.0.0/0 → IGW` | ALB (≥ 8 free IPs required per subnet), NAT Gateway (A only) |
| Private app A / B | 10.0.11.0/24, 10.0.12.0/24 | 251 each | `0.0.0.0/0 → NAT` **only during a session**; S3 + DynamoDB prefix lists → gateway endpoints | EKS nodes, all pods (VPC CNI), EKS control-plane ENIs, Jenkins |
| Isolated DB A / B | 10.0.21.0/24, 10.0.22.0/24 | 251 each | **local only** — no IGW, no NAT | RDS primary / Multi-AZ standby |

**AZ choice:** `us-east-1a` + `us-east-1b` by name, but AZ *names* map to different physical zones per account.
The EKS control plane does not support the zone ID `use1-az3`. ⚠️ Check `aws ec2 describe-availability-zones`
(zone IDs) before fixing the two AZs in `dev.tfvars`.

**Subnet capacity check (VPC CNI):** every pod gets a VPC IP, except host-network pods (aws-node, kube-proxy,
node-exporter). With the default `WARM_ENI_TARGET=1`, a t3.large reserves 24–36 IPs (2–3 ENIs × 12). Worst
case DEMO: 2 nodes in one AZ + 1 replacement node = 3 × 36 = 108 IPs + ~4 control-plane ENIs ≈ 112 out of 251.
**/24 is sufficient; prefix delegation is not needed** (it would raise max-pods to 110 but requires free
contiguous /28 blocks and is pointless at ~16 pods per node). The DB subnets could be /26; /24 is kept for
simplicity (no cost).

**Required subnet tags:** public `kubernetes.io/role/elb = 1`; private app `kubernetes.io/role/internal-elb = 1`
(the ALB controller uses these to discover subnets). VPC: `enableDnsSupport` and `enableDnsHostnames` = true.

**Cost of the persistent VPC:** VPC, subnets, route tables, IGW, gateway endpoints, security groups and NACLs are
**free**. The only charged networking items are the NAT Gateway, its Elastic IP, ALB public IPs, and data
processing — all session-scoped. **No public IPv4 address exists between sessions** (each costs $0.005/h).

### 2.2 Outbound access — NAT Gateway strategy

What private workloads need to reach: ECR (API + image layers in S3), STS / EKS / EC2 / ELB / CloudWatch /
DynamoDB APIs, Docker Hub / quay.io / registry.k8s.io (datastore and monitoring images), GitHub (Jenkins),
Resend API (notification e-mail), Helm chart repositories.

| Option | Cost / 4 h session | Pros | Cons |
|---|---|---|---|
| **A. 1 NAT Gateway (AZ a)** — *chosen* | $0.18 + $0.045/GB processed + EIP $0.02 | Nodes private; one resource to create/destroy | Single point of failure for egress; AZ-b traffic crosses AZs ($0.01/GB each way); if AZ a fails, AZ b loses internet |
| B. 1 NAT per AZ | $0.36 + data + 2 EIPs | AZ-independent egress | Doubles NAT cost for no visible demo benefit |
| C. Public nodes + restrictive SGs | 2–3 × $0.02 (public IPv4) | Cheapest, no NAT | Nodes have public IPs (rev-1 design); weaker isolation story |
| D. Interface endpoints only (ecr.api, ecr.dkr, sts, logs, ec2, elasticloadbalancing…) | ≈ 6 × 2 AZ × $0.01 × 4 h ≈ $0.48 + data | No internet path at all | **More expensive than NAT**, and still cannot reach Docker Hub, GitHub or Resend |
| **E. Gateway endpoints S3 + DynamoDB** — *added to A* | **$0** | ECR **layer downloads** (served from S3), backups and DynamoDB audit writes bypass the NAT → lower NAT data charges | Only S3 and DynamoDB |

Decision: **A + E** in both DEV and DEMO; **C** is the documented fallback (`network_mode = "public-nodes"`)
if NAT creation is denied ⚠️ or the NAT cost needs cutting in DEV. Gateway endpoints live in **foundation**
(free, persistent). The NAT Gateway, its EIP and the `0.0.0.0/0` route live in **session** and are destroyed
at every shutdown.

**Docker Hub rate limit risk:** every pull goes out through the same NAT IP (anonymous limit ~100 pulls / 6 h
per IP). Use the identical official images from **ECR Public** (`public.ecr.aws/docker/library/redis`, `mongo`,
`rabbitmq`) in the EKS overlay (📝) — no Docker Hub dependency, and ECR Public is served from AWS.

### 2.3 Security groups (📝 — all persistent, in foundation, except where noted)

| SG | Inbound | Notes |
|---|---|---|
| `aulara-alb` | 443 (and 80 → redirect) from `0.0.0.0/0` | Created and owned by the **ALB controller** (session); listed for completeness |
| `aulara-nodes` | from ALB SG on 80 / 8080 (IP targets); all from itself; 443 + 10250 from the EKS cluster SG | Attached to nodes via the launch template. The ALB controller adds the ALB → node rules itself |
| EKS cluster SG | managed by EKS (session) | Control plane ↔ kubelet |
| `aulara-rds` | 5432 **only** from `aulara-nodes` | No CIDR rules; `publicly_accessible = false` |
| `aulara-jenkins` | **none** | Admin access through SSM port forwarding (§10) |

Because `aulara-nodes` is persistent, the database layer can reference it **without depending on the session
layer** — RDS is created once and never needs to know which cluster is running.

### 2.4 EKS API endpoint

Planned: **private + public endpoint**, public access restricted by CIDR.

⚠️ Conflict to resolve in the first session: CloudShell (our operator console, because Application Control blocks
`helm` on the Windows workstation) has **changing AWS-owned IPs**, so it cannot be put in a /32 allow-list. Options,
in order of preference:
1. **CloudShell VPC environment** in a private app subnet → uses the private endpoint; public endpoint can then
   be restricted to the Jenkins NAT EIP / or disabled. ⚠️ requires `cloudshell:CreateEnvironment` with VPC config.
2. Public endpoint open (`0.0.0.0/0`) — still requires a signed IAM identity (`voclabs`/`LabRole`) for every
   call. Acceptable for a lab; documented as a residual risk.

Jenkins (private subnet) always uses the **private** endpoint.

---

## 3. Load balancing — ALB with the AWS Load Balancer Controller

### 3.1 Design (📝 planned)

```text
Internet ──► ALB (public A + B, listener 443; 80 → 301 to 443)
              ├─ rule  /api, /api/*   ──► TargetGroup (ip) ──► pods of Service api-gateway :8080
              └─ rule  /*  (default)  ──► TargetGroup (ip) ──► pods of Service frontend    :80
                                              api-gateway ──► user-service:8081, course-service:8082, …
```

- One `Ingress` in namespace `aulara` (`ingressClassName: alb`, `alb.ingress.kubernetes.io/scheme:
  internet-facing`, `target-type: ip`, `group.name: aulara`, per-target health-check paths:
  frontend `/healthz` (exists in `nginx.conf` ✅), gateway `/actuator/health/readiness`).
- `frontend` Service changes from `LoadBalancer` to **ClusterIP**; `api-gateway` stays ClusterIP. **No NLB is
  created** alongside the ALB.
- **No frontend rebuild needed:** the image is built with `VITE_API_BASE_URL=""` (Dockerfile default ✅), so the
  SPA calls the relative `/api/...` on its own origin. On the ALB that path is routed straight to the gateway;
  nginx's `/api` proxy simply receives no traffic. It is **kept** for LOCAL and the NLB fallback.
- The gateway keeps JWT validation, token blacklist, rate limiting, CORS and routing. Nothing moves to the ALB.

**IP vs instance targets**

| | `ip` (chosen) | `instance` |
|---|---|---|
| Service type required | ClusterIP | NodePort |
| Path | ALB → pod directly | ALB → any node → kube-proxy → pod (extra hop, possibly cross-AZ) |
| Health checks | real per-pod readiness | per node port, less precise |
| Requirement | VPC CNI (present) | none |

### 3.2 Changes required for correctness behind an ALB (📝, configuration only)

| Topic | Current state (🟦) | Required on ALB |
|---|---|---|
| Client IP for login / refresh / sign-up rate limits | `aulara.auth.trusted-proxy-count: ${TRUSTED_PROXY_COUNT:0}` → uses the socket address | With IP targets the socket address is an **ALB node IP**: every user shares one rate-limit bucket → mass lockouts. Set `TRUSTED_PROXY_COUNT=1` (ALB appends exactly one `X-Forwarded-For` hop) |
| CORS | `CORS_ALLOWED_ORIGINS` env; local finding: browsers send `Origin` on every POST ✅ | Set to the **public URL** (`https://app.<domain>` or the ALB DNS name). Behind TLS termination the gateway sees `http`, so a same-origin request still looks cross-origin unless the origin is allow-listed |
| Graceful rollouts | `preStop: sleep 5` ✅ (0 failed / 156 requests through kube-proxy) | ALB target deregistration propagates in several seconds: raise `preStop` to **15–20 s**, `terminationGracePeriodSeconds ≥ 45`, target group `deregistration_delay = 20–30 s`, and enable **pod readiness gates** (namespace label `elbv2.k8s.aws/pod-readiness-gate-inject=enabled`) so a new pod counts as ready only once the ALB sees it healthy |
| HTTPS | none | ACM certificate for `app.<own domain>` (DNS validation by CNAME at the registrar — free; Route 53 hosted zone optional at $0.50/month). ACM **cannot** issue for `*.elb.amazonaws.com` |

**Without a domain:** DEV runs plain HTTP with demo accounts only (throwaway passwords). DEMO should use HTTPS.
If ACM is denied ⚠️, an imported self-signed certificate encrypts the traffic but shows a browser warning —
acceptable for DEV, poor for the defence.

### 3.3 IAM — the main risk of this choice

The ALB controller calls `elasticloadbalancing:*` and several `ec2:*` APIs. The standard way to give it permissions
(IRSA or EKS Pod Identity) **requires creating an IAM role / OIDC provider — not possible in the Learner Lab**.
The only path is the **node instance role (`LabRole`) through IMDS**:

- Node launch template: IMDSv2 required, **hop limit 2** (pods are one hop away from the node).
- Controller flags `--aws-region=us-east-1 --aws-vpc-id=<vpc>` (avoids metadata lookups).
- ⚠️ Verify `LabRole` actually allows `elasticloadbalancing:CreateLoadBalancer`, `CreateTargetGroup`,
  `RegisterTargets`, `ec2:AuthorizeSecurityGroupIngress`, `ec2:CreateSecurityGroup`, `ec2:DescribeCoipPools`.

**Fallback (`ingress_mode = "nlb"`):** the revision-1 path, already validated on kind: `frontend` Service
`type: LoadBalancer` with NLB annotations → created by the EKS-managed cloud controller with the cluster role;
nginx proxies `/api` to the gateway. Same application, no controller needed, no layer-7 routing.

---

## 4. Terraform — lifecycle layers (📝 planned; no Terraform files exist yet)

### 4.1 Layout

```text
terraform/
├── bootstrap/      local state → creates the state bucket, then nothing else
├── foundation/     created once, kept
├── database/       RDS lifecycle, independent
├── session/        created at session start, destroyed at session end
├── modules/        network, ecr, rds, eks, nodegroup, jenkins, alerting …
└── environments/
    ├── dev.tfvars
    └── demo.tfvars
```

| Layer | Resources | Lifecycle | Idle cost |
|---|---|---|---|
| **bootstrap** | S3 state bucket (`aulara-tfstate-<account>`): versioning, SSE-S3, Block Public Access, bucket policy denying non-TLS access, `prevent_destroy` | Once; local state migrated into the bucket with `terraform init -migrate-state` | ~$0 |
| **foundation** | VPC, 6 subnets, IGW, 3 route-table families (**no inline routes**), S3 + DynamoDB gateway endpoints, persistent SGs (`aulara-nodes`, `aulara-rds`, `aulara-jenkins`), 9 ECR repos + lifecycle policies, S3 backups bucket + lifecycle, DynamoDB `aulara-audit` / `aulara-incidents`, SNS topic `aulara-alerts` + e-mail subscription, remediation Lambda | Once, rarely changed | ≈ $0.30–0.50/month (ECR) |
| **database** | DB subnet group, RDS `aulara-db` (PostgreSQL 17), parameter group, backup settings, `deletion_protection = true`, final-snapshot on delete | Create once; stop/start between sessions; snapshot + delete for long gaps | $2.30/month stopped (Single-AZ, 20 GB) |
| **session** | EKS cluster, managed node group, managed add-ons, NAT Gateway + EIP + `aws_route 0.0.0.0/0`, Jenkins EC2, CloudWatch alarms, Container Insights add-on, log groups with retention | `apply` at start, `destroy` at end | $0 after destroy |

**Why SNS and Lambda moved to foundation (deviation from the brief):** both are free when idle, and an SNS
e-mail subscription must be re-confirmed every time it is re-created. The **alarms** that trigger them depend on
session resources (cluster, node group) and stay in **session**.

### 4.2 Ownership rules (no resource has two owners)

| Resource | Owner | Rule |
|---|---|---|
| Private route tables | foundation | Declared **without inline `route` blocks**; the NAT route is a separate `aws_route` in session — otherwise every foundation `apply` would delete the session's route |
| ALB, target groups, ALB SG, listener rules | **ALB controller** | Never in Terraform. Delete the `Ingress` before destroying the cluster |
| EBS volumes of PVCs | **EBS CSI driver** | Delete PVCs / namespaces before destroying the cluster |
| EKS managed add-ons (vpc-cni, coredns, kube-proxy, ebs-csi, metrics-server, cloudwatch-observability) | session Terraform | Destroyed with the cluster |
| Helm releases (ALB controller, kube-prometheus-stack, cluster-autoscaler) | session **bootstrap script** run in CloudShell | Not via the Terraform Helm provider (fragile when the cluster is created in the same apply) |
| RDS master password | database layer | `manage_master_user_password` (Secrets Manager, $0.40/month) ⚠️ or random password in **state** (state is sensitive — see 4.3) |

Cross-layer inputs: `terraform_remote_state` (read-only) of foundation outputs (VPC, subnets, SGs, route tables)
and database outputs (endpoint, port). **Session destroy can never touch** state, ECR, backups, DynamoDB, VPC or
RDS — they are in other states.

### 4.3 State management

- One bucket, three keys: `foundation/terraform.tfstate`, `database/terraform.tfstate`,
  `session/terraform.tfstate` (one session key: DEV and DEMO never run at the same time; the tier is a variable).
- **Native S3 locking:** `backend "s3" { use_lockfile = true, encrypt = true }` (Terraform ≥ 1.11). The
  DynamoDB lock table of revision 1 is **dropped** (deprecated mechanism).
- Lifecycle on the state bucket: keep the 10 most recent non-current versions; abort incomplete multipart uploads
  after 1 day.
- State and saved plans can contain the RDS password, endpoints and resource IDs → never committed
  (`*.tfstate*`, `*.tfplan` in `.gitignore` 📝), never pasted into chats or tickets.
- **Recovery:** corrupted state → restore the previous S3 object version; stale lock → `terraform force-unlock
  <id>` after confirming no apply is running; lost bootstrap → re-create the bucket with the same name and
  `terraform import`.
- ⚠️ **CloudShell limit:** `$HOME` is 1 GB persistent and the AWS provider binary is several hundred MB. Put
  `TF_PLUGIN_CACHE_DIR` under `/tmp` (re-downloaded each session, ~1 minute) and keep only the code in `$HOME`.

---

## 5. Compute — EKS cluster and worker nodes

- **EKS 1.37** (✅ confirmed in standard support in this account). Standard support price: $0.10/h. Cluster role
  and node role: `LabRole` / `LabInstanceProfile`. Authentication mode: API (access entries); `voclabs` and
  `LabRole` → `AmazonEKSClusterAdminPolicy`.
- **Managed node group**: EKS-optimized Amazon Linux 2023 AMI, 20 GB gp3 root, IMDSv2 hop limit 2, private app
  subnets, `aulara-nodes` SG. DEV `desired = min = max = 2`; DEMO `desired = 3, min = 3, max = 3` (or `max = 4`
  with the Cluster Autoscaler).

### 5.1 What a t3.large really offers (estimate — confirm with `kubectl describe node`)

| | Raw | Reserved | Allocatable to pods |
|---|---|---|---|
| Memory | 8 GiB (~7.7 GiB seen by the kernel) | kube-reserved 255 Mi + 11 Mi × 35 pods ≈ 640 Mi; eviction threshold 100 Mi | **≈ 7.0 GiB** |
| CPU | 2 vCPU | kube-reserved ≈ 70 m | **≈ 1.93 vCPU** |
| Max pods | – | ENI limit: 3 ENIs × (12 − 1) + 2 | **35** with default VPC CNI, no prefix delegation — confirm with `kubectl get node -o jsonpath='{.items[*].status.allocatable.pods}'` |

**CPU burst credits:** a t3.large's baseline is **30 % per vCPU (0.6 vCPU sustained per node)**. Starting nine
JVMs at once, or running a load test, consumes credits. In *unlimited* mode (the t3 default) surplus usage is
billed at $0.05 per vCPU-hour — typically $0.00–0.10 per session, not a performance cliff. ⚠️ Check whether Academy
forces *standard* mode (then the CPU is throttled to baseline once credits run out — load tests would show it).

**t3.large vs t3.xlarge:** 4 × t3.large and 2 × t3.xlarge give the same vCPU/RAM at the same price, but more,
smaller nodes give better failure isolation and pod spread. **Keep t3.large.** Revisit only if measured usage
on EKS exceeds ~80 % of allocatable memory.

---

## 6. Kubernetes Services — corrected inventory

Revision 1 said "12 Services" but listed 13 (it counted the planned `postgres` ExternalName). Corrected:

### 6.1 Application Services (namespace `aulara`) — 🟦 existing in `deploy/k8s/base`

| Service | Type on EKS | Port(s) | Selects | Exposed? |
|---|---|---|---|---|
| frontend | ClusterIP (was LoadBalancer) | 80 | `app: frontend` | via ALB only |
| api-gateway | ClusterIP | 8080 | `app: api-gateway` | via ALB only (`/api`) |
| organization-service | ClusterIP | 8087 | `app: organization-service` | no |
| user-service | ClusterIP | 8081 | `app: user-service` | no |
| course-service | ClusterIP | 8082 | `app: course-service` | no |
| session-service | ClusterIP | 8083 | `app: session-service` | no |
| subscription-service | ClusterIP | 8084 | `app: subscription-service` | no |
| payment-service | ClusterIP | 8085 | `app: payment-service` | no |
| notification-service | ClusterIP | 8086 | `app: notification-service` | no |
| rabbitmq | ClusterIP | 5672, 15672 (management) | rabbitmq-0 | no — management via `kubectl port-forward` |
| redis | ClusterIP | 6379 | redis-0 | no |
| mongodb | ClusterIP | 27017 | mongodb-0 | no |
| ~~postgres~~ | **removed** on EKS (with the `postgres` StatefulSet) | – | – | RDS reached by its real hostname (§9.4) |

**Application Services on EKS: 12** (all ClusterIP). **Headless Services: 0** — the StatefulSets have one replica
each and nothing needs per-pod DNS. **Ingress objects: 1** (not a Service).

### 6.2 Other Services (estimates — confirm with `kubectl get svc -A` after deployment)

| Namespace | Services | DEV | DEMO |
|---|---|---|---|
| default | `kubernetes` | 1 | 1 |
| kube-system | `kube-dns`, `metrics-server`, `aws-load-balancer-webhook-service`, `eks-extension-metrics-api` | 4 | 4 |
| kube-system (created by kube-prometheus-stack) | coredns, kube-proxy and kubelet scrape Services (etcd / scheduler / controller-manager scraping **disabled** — not reachable on EKS) | 3 | 3 |
| monitoring | prometheus, alertmanager, grafana, operator, kube-state-metrics, node-exporter + 2 headless (`prometheus-operated`, `alertmanager-operated`) | 8 | 8 |
| amazon-cloudwatch | webhook + agent Services | 0 | ~3 |
| **Total** | | **≈ 28** | **≈ 31** |

**Only the ALB is internet-facing.** RDS, MongoDB, Redis, RabbitMQ (incl. its management UI), Prometheus, Grafana
and every business microservice are reachable only inside the VPC. Administrators use `kubectl port-forward`
(authenticated by IAM + RBAC). No pod IP is hard-coded anywhere: services call each other by Service DNS name
(`application-k8s.yml` ✅).

---

## 7. Communication flows (from the code — 🟦 existing)

### 7.1 North–south
`Browser → ALB → frontend pods` (static SPA) and `Browser → ALB /api → api-gateway pods → business Service → pod`.
The gateway reads Redis on **every authenticated request** (token blacklist) and on login / refresh / sign-up
(rate limits).

### 7.2 Synchronous HTTP between services (Service DNS)

| Caller | Calls |
|---|---|
| api-gateway | all 7 services (path routes) |
| organization-service | user, course, notification |
| user-service | organization (entitlements), notification |
| course-service | user, subscription |
| session-service | course, user, subscription |
| subscription-service | user |
| payment-service | user, subscription |
| notification-service | user; Resend API over the internet (via NAT) |

### 7.3 Asynchronous events (RabbitMQ exchange `tutoring.events`; transactional outbox → durable queues with DLQ → idempotent inbox)

| Publisher | Events | Consumers |
|---|---|---|
| organization | organization / branch created-updated (**registry**) | user, course, session, subscription, payment, notification |
| organization | SaaS subscription changed; billing reminder | course; notification |
| course | enrollment activated / ended | organization |
| session | attendance marked / corrected | subscription, notification |
| session | session created / cancelled / rescheduled, teacher substituted, change request decided | notification |
| subscription | subscription created; unentitled attendance | payment; payment + notification |
| subscription | expired / expiring / renewal requested / decided | notification |
| payment | charge created, payment recorded | notification |

### 7.4 Data access

| Store | Users | Path |
|---|---|---|
| RDS PostgreSQL 17 — 6 databases, role `aulara_app` (`NOSUPERUSER NOBYPASSRLS`), `FORCE ROW LEVEL SECURITY` on tenant tables | organization, user, course, session, subscription, payment | private app subnet → isolated DB subnet, 5432 |
| MongoDB | notification | Service `mongodb` |
| Redis (AOF on a PVC) | api-gateway (blacklist, rate limits), user-service (login lockout) | Service `redis` |
| DynamoDB `aulara-audit` | organization (after-commit audit mirror ✅ tested with DynamoDB Local) | DynamoDB **gateway endpoint** |
| ECR | kubelet (image pulls) | ECR API via NAT; layers via **S3 gateway endpoint** |

---

## 8. Pod inventory and capacity (recalculated)

### 8.1 Pods per namespace

| Namespace | Workload | Controller | DEV | DEMO |
|---|---|---|---|---|
| **aulara** | frontend | Deployment | 1 | 2 |
| | api-gateway | Deployment + HPA | 1 (HPA 1–5) | 2 (HPA **2**–5) |
| | user-service | Deployment | 1 | 2 |
| | organization, course, session, subscription, payment, notification | Deployment | 6 | 6 |
| | rabbitmq-0, redis-0, mongodb-0 | StatefulSet | 3 | 3 |
| | *subtotal* | | **12** | **15** |
| **monitoring** | Prometheus, Alertmanager, Grafana, operator, kube-state-metrics | StatefulSet / Deployment | 5 | 5 |
| | node-exporter | DaemonSet | 2 | 3 |
| **kube-system** | aws-node, kube-proxy, ebs-csi-node | DaemonSets | 6 | 9 |
| | CoreDNS | Deployment | 2 | 2 |
| | ebs-csi-controller | Deployment | 2 | 2 |
| | metrics-server | Deployment | 1 | 2 |
| | aws-load-balancer-controller | Deployment | 1 | 2 |
| | cluster-autoscaler (optional) | Deployment | 0 | 1 |
| **amazon-cloudwatch** | controller-manager | Deployment | 0 | 1 |
| | cloudwatch-agent, fluent-bit | DaemonSets | 0 | 6 |
| **Total (steady state)** | | | **31** | **48** |

Init containers are **not** pods (organization-service's `wait-for-registry-consumers` runs inside its pod).
`config-server`, `discovery-server`, `postgres` and DynamoDB Local are **not deployed** on EKS.

**Temporary / peak pods**

| Situation | DEV | DEMO |
|---|---|---|
| Gateway HPA at maximum (5) | +4 → 35 | +3 → 51 |
| Rolling update — current `Jenkinsfile` calls `set image` on **all** deployments, then waits (🟦) | up to +9 surge pods → 40 | up to +11 → 59 |
| One-off jobs: RDS init Job (first deployment only), kube-prometheus-stack admission hooks (install only) | +1–2, minutes | same |
| Backup / restore (`scripts/aws/*.sh` use `kubectl exec` / `cp`, not Jobs) | +0 | +0 |
| After losing one node | DaemonSet pods of that node disappear (−4 / −5); others reschedule | same |
| **Max per node** | 35 | 35 — at most ~20 per node even at peak |

### 8.2 Requests (what the scheduler reserves)

Application values are from the manifests (🟦); monitoring and system values are **estimates** — the planned
Helm values must set them explicitly.

| Group | DEV memory | DEV CPU | DEMO memory | DEMO CPU |
|---|---|---|---|---|
| 7 business services (512 Mi / 100 m each; DEMO user ×2) | 3,584 Mi | 700 m | 4,096 Mi | 800 m |
| api-gateway (384 Mi; CPU **250 m** proposed, see §11) | 384 Mi | 250 m | 768 Mi | 500 m |
| frontend (32 Mi / 20 m) | 32 Mi | 20 m | 64 Mi | 40 m |
| rabbitmq 256 Mi, redis 64 Mi, mongodb 256 Mi | 576 Mi | 250 m | 576 Mi | 250 m |
| Monitoring stack (Prometheus 512 Mi …) | ~960 Mi | ~300 m | ~1,000 Mi | ~320 m |
| kube-system (incl. ALB controller, metrics-server, CA) | ~750 Mi | ~700 m | ~1,400 Mi | ~1,250 m |
| CloudWatch agent + Fluent Bit (requests overridden to ~100 m / 128 Mi per agent) | – | – | ~500 Mi | ~500 m |
| **Total requests** | **≈ 6.2 GiB** | **≈ 2.2 vCPU** | **≈ 8.2 GiB** | **≈ 3.7 vCPU** |
| **Allocatable** | 14.0 GiB | 3.86 vCPU | 21.0 GiB | 5.79 vCPU |
| **Utilisation of allocatable** | 44 % | 57 % | 39 % | 64 % |

Memory **limits** of the application alone add up to ~8.3 GiB (DEV) — overcommitted relative to requests, which
is normal; the JVMs are capped at 65 % of their limit (`MaxRAMPercentage=65`), so the heap stays ≤ ~585 MiB.

**Expected real usage (estimate, to be measured with `kubectl top`):** ~400–500 MiB per Spring service at rest
→ ~4.2 GiB for the application + ~1.2 GiB monitoring + ~0.8 GiB system ≈ **6.2 GiB in DEV**. No per-pod
measurement has been recorded yet in `docs/LOCAL_VALIDATION.md` — that is the first item of the validation
plan.

### 8.3 Failure capacity

| Scenario | DEV (2 nodes) | DEMO (3 nodes) |
|---|---|---|
| One node lost | Survivor: 7.0 GiB / 1.93 vCPU allocatable vs ~6.0 GiB / ~2.0 vCPU of non-DaemonSet requests → **CPU over-committed: some pods stay Pending** until the replacement node joins (~3–5 min) | Survivors: 14 GiB / 3.86 vCPU vs ~7.9 GiB / ~3.3 vCPU → **fits** (85 % CPU) |
| Lost node held a StatefulSet | Its pod **cannot move to the other AZ** (EBS is zonal) → Pending until a node returns in that AZ | same |
| Full rolling update (all at once) + HPA at 5 | 10.7 GiB / 3.4 vCPU → fits | 13.5 GiB / 5.1 vCPU → fits, tight on CPU |

Conclusions: DEV is **not** fault-tolerant (accepted for training); DEMO survives one node failure. Planned
improvements: Jenkins rolls deployments **one at a time** (📝 `Jenkinsfile` change), and every Deployment uses
`maxSurge: 1, maxUnavailable: 0`.

### 8.4 IP consumption
≈ 24–36 IPs per node (VPC CNI warm pool) → DEV ≈ 60, DEMO ≈ 90 IPs across the two private /24 subnets (≤ 50 %
of one subnet even if all nodes land in one AZ).

---

## 9. Scheduling, high availability and failure behaviour

### 9.1 How placement actually works
The diagrams of earlier revisions showed an **illustrative** placement. In reality:
1. **Filter** — the scheduler keeps nodes with enough unreserved CPU/memory requests, matching taints/tolerations,
   affinity and **volume topology** (a pod with an EBS volume can only go to that volume's AZ).
2. **Score** — spreads pods, balances resources, honours soft preferences.
3. **Bind** — the kubelet on the chosen node starts the pod.

**After a node failure** the node becomes `NotReady`, gets the `unreachable` taint, and its pods are evicted after
`tolerationSeconds` (default 300 s), then rescheduled elsewhere. 📝 DEMO: set `tolerationSeconds: 30` on
stateless Deployments to cut this to ~1 minute. Soft constraints are **not re-applied** when the node comes back;
`kubectl rollout restart` rebalances.

**DaemonSets** (aws-node, kube-proxy, ebs-csi-node, node-exporter, CloudWatch agents) put one pod on every node —
their requests are paid N times. **HPA** creates pods that go through the same filter/score; if none fit, they
stay Pending (Cluster Autoscaler, if enabled, adds a node). **Rolling updates** need room for the surge pod
before the old one terminates.

Demonstration in the lab (📝): `kubectl get pods -n aulara -o wide` and `kubectl get nodes -L
topology.kubernetes.io/zone` after deployment and after a node drain.

### 9.2 Constraints (📝 eks overlay)

| Workload | Constraint | Hard or soft | Why |
|---|---|---|---|
| frontend, api-gateway, user-service (DEMO, 2 replicas) | `topologySpreadConstraints` on `topology.kubernetes.io/zone`, maxSkew 1 | **soft** (`ScheduleAnyway`) | Hard zone spread would leave a replica Pending after an AZ loss |
| same | `podAntiAffinity` on `kubernetes.io/hostname` | **soft** (preferred) | Replicas on different nodes when possible; never blocks recovery |
| same | `PodDisruptionBudget minAvailable: 1` | – | Node drains / upgrades keep one copy serving |
| single-replica Deployments | **no PDB** | – | A `minAvailable: 1` PDB on one replica blocks node drains forever |
| StatefulSets | gp3 StorageClass with `volumeBindingMode: WaitForFirstConsumer` | – | EBS created in the AZ where the pod was first scheduled |
| any | no `nodeSelector` / manual pinning | – | Let the scheduler place pods |

### 9.3 Which services can safely run 2 replicas

Findings from the code (🟦):
- `OutboxRepublisher` selects `PENDING` rows **without** `FOR UPDATE SKIP LOCKED` → two replicas publish the same
  rows. Consumers' idempotent inbox makes this harmless, but it doubles the publishing work.
- Scheduled business jobs have **no distributed lock** (no ShedLock):

| Service | `@Scheduled` jobs | Replicate in DEMO? |
|---|---|---|
| user-service | refresh-token purge, import purge (idempotent deletes) | **Yes (2)** — on the login path of every demo |
| organization-service | dunning, renewal invoices, trial expiry / reminder, purges, usage reconciliation | **No** — duplicate invoices / e-mails risk |
| session-service | session generation | **No** — duplicate sessions risk |
| subscription-service | expiry / renewal scheduler | **No** |
| course, payment, notification | outbox only | Possible later (inbox + RabbitMQ competing consumers are safe); not needed for the demo |

Replicating organization / session / subscription first requires a lock (ShedLock on Postgres, or Kubernetes
leader election) — **application change, out of scope** for this revision.

**Database connections:** no Hikari pool size is configured → default **10 per pod**. DEMO = 9 Postgres-using
pods × 10 = 90 connections, plus rolling-update surge. A `db.t4g.micro` (~1 GiB) allows roughly 80–110
connections → **too tight**. Plan: `db.t4g.small` (~2 GiB, ~200 connections) and/or `maximumPoolSize: 5`.

### 9.4 Dependency graph and single points of failure

```mermaid
flowchart LR
  ALB --> FE[frontend ×2]
  ALB --> GW[api-gateway ×2]
  GW --> R[(Redis ×1)]
  GW --> US[user-service ×2]
  US --> R
  US --> PG[(RDS)]
  US --> OS[organization ×1]
  OS --> PG
  GW --> OTHER[course / session / subscription / payment ×1]
  OTHER --> PG
  OTHER --> MQ[(RabbitMQ ×1)]
  MQ --> NS[notification ×1] --> MG[(MongoDB ×1)]
  NS --> RESEND[Resend via NAT]
```

| Component | DEMO replicas | Failure impact | Recovery | Remaining limitation |
|---|---|---|---|---|
| ALB | AWS-managed, 2 AZs | – | AWS | – |
| frontend / gateway | 2 | none if one pod / node fails | Service routes to survivor; Deployment recreates | – |
| **Redis** | 1 | Blacklist checks are **fail-closed** by default (`aulara.auth.revocation.fail-closed=true`): **every authenticated request is rejected** until Redis returns | Pod restart ~10–30 s (AOF on PVC); node loss → Pending until a node exists in its AZ | **Hard SPOF for the whole API** |
| RabbitMQ | 1 | No event loss (outbox keeps rows `PENDING`), but notifications / registry / billing events are **delayed** | Pod restart; outbox republishes | Unconsumed messages live on a zonal EBS volume |
| MongoDB | 1 | Notifications unavailable; core flows unaffected | Pod restart | zonal |
| organization / session / subscription | 1 | Their features unavailable for ~30–60 s (JVM start) | Deployment recreates the pod | needs a scheduler lock before replication |
| RDS | Multi-AZ (DEMO) | Failover ~60–120 s; connections reset | Hikari reconnects | DEV Single-AZ: outage until reboot |
| NAT Gateway | 1 | No e-mail, no image pulls, no Jenkins → GitHub; running pods keep serving | Re-create (session Terraform) | AZ-a dependency |
| EKS control plane | AWS HA | Running pods keep serving | AWS | – |

### 9.5 Failure types and the test plan (📝 not executed — runtime tests are excluded from this revision)

| Failure | How to inject | What to measure |
|---|---|---|
| Container crash | `kubectl exec … kill 1` | restart time, failed requests (k6) |
| Pod loss | `kubectl delete pod` (gateway, user-service) | 5xx count, p95 latency, recovery time |
| Node loss | `kubectl drain` / terminate one EC2 | rescheduling time, Pending pods, error rate |
| AZ loss (simulated) | cordon + drain all nodes of one AZ | which StatefulSets go Pending; API availability |
| Database | `aws rds reboot-db-instance --force-failover` (Multi-AZ) | failover time, failed transactions |
| Messaging | scale `rabbitmq` to 0 for 2 min | outbox backlog (`aulara.outbox` metrics), drain time, duplicates (should be 0 in business data) |
| Redis | scale `redis` to 0 | confirms the fail-closed SPOF |
| Network | remove the NAT route | which features degrade (e-mail, pulls) |

Already measured locally ✅: rolling update **0 failed / 156 requests** with `preStop: sleep 5` (kind,
kube-proxy). **No zero-downtime or HA claim is made for AWS until these tests run there.**

---

## 10. Jenkins (Deliverable #2)

| | Plan |
|---|---|
| Instance | **t3.medium** (4 GiB; $0.042/h). t3.small (2 GiB) cannot run Maven + Testcontainers + Docker builds of 9 images. Add 4 GiB swap; 40 GB gp3 root. Measure: if `mvn verify` + image builds exceed ~25 min, use t3.large for build-heavy sessions |
| Placement | **Private app subnet A**, no public IP, SG with **no inbound rule** |
| Admin UI | **SSM Session Manager port forwarding** (`AWS-StartPortForwardingSession` → localhost:8080) ⚠️ needs SSM permissions on `LabRole`; fallback: public IP with 8080 open to the operator's /32 only |
| Image | Built from the existing `jenkins/` folder (🟦 Dockerfile, plugins.txt) — **without** `init.groovy.d/00-local-unsecured.groovy`, which disables authentication and is for local use only. Security realm + admin password from a session secret |
| GitHub trigger | A private Jenkins cannot receive webhooks. **Chosen: SCM polling `H/2 * * * *`** (outbound only, ≤ 2 min latency). Alternatives rejected: public webhook endpoint (exposes Jenkins), third-party relays such as smee.io (sends repository events through a third party), ALB rule restricted to GitHub hook IP ranges (possible but couples Jenkins to the app ALB) |
| AWS access | `LabInstanceProfile` → ECR push, EKS deploy through the **private** endpoint (access entry for `LabRole`). No keys stored |
| Lifecycle | session layer, `enable_jenkins` flag: DEV only when testing CI; DEMO for the whole session. Optional persistent 30 GB cache volume (Maven repository, Docker layers, Trivy DB) in foundation, pinned to AZ a: +$2.40/month, saves ~10 min per session |
| Deploy behaviour | 📝 change the `Deploy to EKS` stage to roll out **one deployment at a time** (current loop sets all images first — see §8.1) |

---

## 11. Autoscaling

- **HPA (pods)** — 🟦 existing for api-gateway (`hpa.yaml`: 1–5, CPU 70 %). Finding: 70 % of a **100 m** request
  is only 70 m, so the gateway scales out at almost any traffic. 📝 Raise the gateway CPU request to **250 m**
  before trusting the 70 % target. DEMO overlay: `minReplicas: 2` (HPA can never drop below the redundancy
  floor); scale-down stabilisation 300 s. **No memory-based HPA** for JVMs (the heap does not shrink, so memory
  never comes down). No HPA for services with unlocked scheduled jobs.
- **Cluster Autoscaler (nodes)** — DEV off. DEMO optional ⚠️ (needs `autoscaling:SetDesiredCapacity` etc. on
  `LabRole`), bounds **3 → 4** nodes. Maximum extra cost: one t3.large = $0.083/h.
- **Do not run the Cluster Autoscaler and the remediation Lambda's node scale-out together** — both would change the
  node group size (see §12.3).
- metrics-server: EKS add-on (fallback: upstream manifest); DEV 1 replica, DEMO 2.

---

## 12. Monitoring, logging and remediation (Deliverables #4 and #5)

### 12.1 Prometheus + Grafana — both environments
🟦 ServiceMonitor (`aulara-metrics: "true"` label on the 8 Java Services), PrometheusRule, "Aulara — Overview"
dashboard; ✅ validated locally with a plain Prometheus/Grafana stack (p95 via histogram buckets, 5xx rate, outbox
age). EKS: kube-prometheus-stack via Helm from CloudShell; Prometheus retention **24 h** on a 10 GB gp3 PVC (data
is discarded with the cluster — dashboards are code, nothing is lost). Grafana and Prometheus reached only via
port-forward.

### 12.2 CloudWatch
- DEV: default EC2 / RDS / ALB metrics (free), Lambda logs only.
- DEMO: **Container Insights** (`amazon-cloudwatch-observability` add-on ⚠️ permissions) — the basis of the
  Prometheus vs CloudWatch comparison.
- **Log retention** (📝 set in Terraform, otherwise CloudWatch keeps logs forever): Container Insights
  application/performance logs **1 day** (DEV not enabled) / **3 days** (DEMO); Lambda **7 days**; EKS control-plane
  logging **off** (enable `api` + `audit` for the defence only, 1 day). Ingestion costs $0.50/GB.

### 12.3 Incident workflow — recording vs remediation
1. CloudWatch alarm (node CPU > 75 % for 3 × 1 min; ALB 5xx > threshold; RDS CPU) → SNS `aulara-alerts`.
2. Lambda `aulara-remediation` (role `LabRole`):
   - **Records** the incident: DynamoDB `aulara-incidents` (time, alarm, metric, value) + JSON report in S3
     (`incidents/` prefix). This is *recording*, not remediation.
   - **Remediates (📝, DEMO, bounded):** for the node-CPU alarm, raises the node group desired size by 1 up to
     `max = 4`, with a 30-minute cooldown recorded in DynamoDB. Only when the Cluster Autoscaler is **disabled**.
3. Kubernetes' own self-healing (restarts, rescheduling, HPA) is the first remediation layer and is shown
   separately in the defence.

The AWS Academy resources `MainMonitoringFunction`, `ModLabRole`, `RoleCreationFunction`, `RedshiftOverwatch`,
`RedshiftEventSubscription` and `RedshiftSNS` are **never modified**. Everything created for Aulara is prefixed
`aulara-` and tagged `Project=aulara`, `Layer=<foundation|database|session>`.

---

## 13. Database lifecycle (RDS PostgreSQL 17)

| Setting | Plan |
|---|---|
| Class | `db.t4g.small` (both environments; avoids a 5–10 min class change between DEV and DEMO) ⚠️ check allowed classes; fallback `db.t3.small` |
| Storage | 20 GB gp3, storage autoscaling **off** (cost control) |
| Multi-AZ | DEV off. DEMO: modify to Multi-AZ **at the start of a rehearsal/defence session** (online, ~20–40 min, no downtime) and back afterwards — or stay Single-AZ if the lab denies it ⚠️ |
| Backups | automated, retention **1 day** (enables point-in-time restore; free up to the database size); manual snapshot before risky changes |
| Protection | `deletion_protection = true`, final snapshot on delete, `publicly_accessible = false` |
| Init | one-off Kubernetes Job running `postgres-init.sql` with the master user. 🟦 The script hard-codes the `aulara_app` password (`aulara-local-app`) → must take the password from a Secret (psql variable) on RDS |

**Between sessions:**
- **Stop** (gap ≤ 7 days): storage only — $2.30/month (Single-AZ). AWS **automatically restarts** a stopped
  instance after 7 days; the session start script checks the status and stops it again if needed.
- **Snapshot + delete** (gap > 7 days): snapshot billed on used data (≈ 1 GB → ~$0.10/month). Restore with the
  **same identifier** `aulara-db` → the endpoint hostname stays the same. Costs ~10–15 min at the next session
  start.

**TLS and the `postgres` alias (correcting revision 1):** RDS for PostgreSQL 17 enforces TLS (`rds.force_ssl =
1` by default). The JDBC URLs (`jdbc:postgresql://${POSTGRES_HOST}:${POSTGRES_PORT}/<db>`) have no `sslmode`, so
pgjdbc uses `prefer`: **encrypted but the certificate is not verified**. With an ExternalName alias `postgres`,
enabling `verify-full` would fail because the certificate names the real RDS hostname. Plan: set
`POSTGRES_HOST` to the **real endpoint** (Terraform output → ConfigMap) and, as a later config change (📝), append
`sslmode=verify-full&sslrootcert=/certs/rds-global-bundle.pem` with the AWS RDS CA bundle mounted from a
ConfigMap. Certificate validation is never disabled.

**Logical backups and RLS ⚠️:** tables owned by `aulara_app` use `FORCE ROW LEVEL SECURITY`; the RDS master
user is not a superuser, so `pg_dump` may fail on RLS-protected tables unless a role with `BYPASSRLS` can be
created on RDS. Therefore **RDS snapshots / PITR are the primary PostgreSQL backup**; `pg_dump` is a secondary,
to be confirmed. `scripts/aws/backup.sh` currently dumps the in-cluster `postgres-0` and needs an EKS mode (📝).

---

## 14. Backup and recovery between sessions

| Data | Where it lives on EKS | Survives teardown? | Plan |
|---|---|---|---|
| PostgreSQL (6 DBs) | RDS | **Yes** | Automated backups + snapshots |
| MongoDB (notifications) | PVC (zonal EBS, deleted with the namespace) | No | 🟦 `backup.sh`: `mongodump` → `kubectl cp` → S3 (`S3_BUCKET`); `restore.sh` next session |
| RabbitMQ messages | PVC | No | **Drain before teardown** (§15 step 2): block new traffic, wait until every queue shows 0 messages, export any DLQ messages to S3 as JSON. Queues/exchanges need no backup — the services re-declare them at startup. Events not yet confirmed by the broker stay in the Postgres outbox (`PENDING`) and are republished next session |
| Redis | PVC | No | **No backup needed:** access tokens live 1 h (`JWT_EXPIRY_HOURS=1`), so every blacklisted token has expired before the next session; lockout and rate-limit counters are meant to be temporary. Refresh tokens are in Postgres (RDS) |
| Prometheus data | PVC | No | Accepted; dashboards and rules are in git |
| Jenkins | EC2 | No (optional cache volume) | Configuration in git (`jenkins/`, `Jenkinsfile`) |
| DynamoDB, S3, ECR | AWS managed | **Yes** | – |

**Restore order (next session):** RDS start → session `apply` → add-ons + ALB controller → datastores →
`restore.sh` (MongoDB) → application → health checks → smoke test.

---

## 15. Session lifecycle and safe cleanup

### 15.1 Start (target ≈ 30–35 min)
1. Check RDS status; start it if stopped (5–10 min, runs in parallel).
2. `terraform apply -var-file=environments/<env>.tfvars` in `session/` (EKS ≈ 12–15 min + nodes ≈ 3–5 min).
3. Helm: ALB controller, kube-prometheus-stack (+ CA in DEMO).
4. Secrets from Parameter Store / CloudShell input → `kubectl apply -k deploy/k8s/overlays/eks` (📝 overlay).
5. Restore MongoDB; smoke test through the ALB.

### 15.2 Shutdown sequence (📝 to be reflected in `scripts/aws/cleanup.sh`, which today covers backup →
namespaces → optional destroy)

| Step | Action | Why this order |
|---|---|---|
| 0 | Confirm account `637423465079`, context `aulara`, `DRY_RUN=1` preview | Never act on the wrong account / cluster |
| 1 | Scale `api-gateway` to 0 (stop new writes) | Freezes business activity before the drain |
| 2 | Wait until outbox tables are empty and RabbitMQ queues show 0 messages; export DLQs to S3 | No event lost |
| 3 | `backup.sh` → MongoDB to S3; optional RDS manual snapshot | Data safe before anything is deleted |
| 4 | **Delete the `Ingress`**; wait until no load balancer tagged `elbv2.k8s.aws/cluster=aulara` remains | The controller must delete the ALB, target groups and its SG **while it still runs** — otherwise they are orphaned and keep billing |
| 5 | Delete namespaces `aulara`, `monitoring`; wait until no PV / `available` EBS volume tagged for the cluster remains | CSI driver deletes the volumes |
| 6 | Uninstall Helm releases (ALB controller **last**) | – |
| 7 | `terraform destroy` in `session/` | EKS, nodes, Jenkins, **NAT Gateway, EIP, NAT route**, alarms, log groups |
| 8 | Stop RDS (or snapshot + delete for > 7 days) | – |
| 9 | Verify: no `aulara`-tagged EKS cluster, EC2 instance, NAT Gateway, unattached EIP, ELB / target group, `available` EBS volume; RDS `stopped` | Lab-owned resources (`MainMonitoringFunction` etc.) are excluded from every query and never deleted |

Kept: VPC, gateway endpoints, SGs, ECR, S3, DynamoDB, SNS/Lambda, state bucket, stopped RDS.

⚠️ **Do not rely on the lab stopping things for you.** Academy stops EC2 instances when the session timer ends, but
the EKS control plane, NAT Gateway, ALB, public IPv4 addresses and RDS **keep billing**; a managed node group may
even try to replace stopped instances.

---

## 16. Cost model (estimates, us-east-1 on-demand list prices — verify with the AWS Pricing Calculator)

### 16.1 Unit prices used
EKS $0.10/h · t3.large $0.0832/h · t3.medium $0.0416/h · NAT $0.045/h + $0.045/GB · public IPv4 $0.005/h · ALB
$0.0225/h + $0.008/LCU-h · RDS db.t4g.small $0.032/h (Multi-AZ $0.065/h) · RDS gp3 $0.115/GB-month (×2 Multi-AZ) ·
EBS gp3 $0.08/GB-month · ECR $0.10/GB-month · S3 $0.023/GB-month · CloudWatch logs $0.50/GB ingested · cross-AZ
$0.01/GB each way · interface endpoint $0.01/h per AZ.

### 16.2 Per 4-hour session

| Item | DEV | DEMO |
|---|---|---|
| EKS control plane | 0.40 | 0.40 |
| Worker nodes (2 / 3 × t3.large) | 0.67 | 1.00 |
| NAT Gateway hours | 0.18 | 0.18 |
| NAT data (~3 / ~4 GB; ECR layers bypass via S3 endpoint) | 0.14 | 0.18 |
| Public IPv4 (NAT EIP + 2 ALB IPs) | 0.06 | 0.06 |
| ALB (+ ~1 LCU) | 0.12 | 0.14 |
| EBS (node roots + PVCs, prorated) | 0.02 | 0.03 |
| RDS (4.5 h incl. start/stop) | 0.15 | 0.29 (Multi-AZ) |
| Jenkins t3.medium + 40 GB (2 h / 4 h) | 0.09 | 0.18 |
| Container Insights + logs | – | 0.30 |
| CPU credits surplus, cross-AZ traffic, Lambda/SNS/DynamoDB, alarms | 0.05 | 0.15 |
| Cluster Autoscaler extra node (1 h, if triggered) | – | 0.08 |
| **Total** | **≈ $1.88** | **≈ $2.99** |
| Overrun to 5 h | ≈ $2.30 | ≈ $3.70 |
| One-off: Route 53 hosted zone (if used) | – | +$0.50 / month |

Both stay below target with margin. A DEMO session at $5 is **not** a goal — the extra $2 buys nothing visible.

### 16.3 Idle cost (nothing running)

| Item | Per day | Per week | Per month |
|---|---|---|---|
| RDS stopped, 20 GB Single-AZ | $0.08 | $0.54 | $2.30 |
| (if left Multi-AZ) | $0.15 | $1.07 | $4.60 |
| RDS snapshot instead of instance (~1 GB used) | <$0.01 | $0.02 | ~$0.10 |
| ECR (lifecycle-limited, ~3–5 GB) | $0.01–0.02 | $0.07–0.12 | $0.30–0.50 |
| S3 (state, backups, reports < 1 GB) | ~$0 | ~$0 | $0.02 |
| VPC, subnets, IGW, gateway endpoints, SGs, DynamoDB, SNS, Lambda | $0 | $0 | $0 |
| Optional Jenkins cache volume 30 GB | $0.08 | $0.55 | $2.40 |
| **Total (RDS stopped, no cache volume)** | **≈ $0.09** | **≈ $0.65** | **≈ $2.80** |

### 16.4 Forgotten resources

| Left running | Per hour | Per day | Per week | Per month |
|---|---|---|---|---|
| EKS control plane | $0.10 | $2.40 | $16.80 | $73.00 |
| One t3.large node | $0.083 | $2.00 | $13.98 | $60.74 |
| NAT Gateway (+ data) | $0.045 | $1.08 | $7.56 | $32.85 |
| ALB | ~$0.031 | $0.73 | $5.12 | $22.27 |
| Unattached EIP / public IPv4 | $0.005 | $0.12 | $0.84 | $3.65 |
| Orphaned 20 GB EBS volume | – | $0.05 | $0.37 | $1.60 |
| RDS db.t4g.small running, Single / Multi-AZ | $0.032 / $0.065 | $0.77 / $1.56 | $5.38 / $10.92 | $23.36 / $47.45 |
| Jenkins t3.medium | $0.042 | $1.00 | $6.99 | $30.37 |
| **Whole DEV stack** | ≈ $0.39 | ≈ $9.30 | ≈ $65 | – |
| **Whole DEMO stack** | ≈ $0.60 | ≈ $14.40 | ≈ $100 | – |

**A forgotten DEMO stack consumes the entire remaining credit in 2–3 days** — even with the nodes stopped by the
lab (≈ $0.26/h for EKS + NAT + ALB + IPs + RDS). Guardrails (📝): end-of-session verification step (§15 step 9);
optional free "janitor" Lambda on a schedule that e-mails via SNS when an `aulara` session resource is older than
5 hours (alert only, no deletion); AWS Budgets alert ⚠️ if available in the lab.

### 16.5 Lifecycle policies (📝 foundation)
- **ECR:** keep the **5** most recent tagged images per repository (Jenkins build numbers), expire untagged images
  after **1 day**, scan on push (basic, free).
- **S3 backups bucket:** `backups/` expire after **30 days**; `incidents/` after **90 days**; non-current versions
  after **7 days**; abort incomplete multipart uploads after 1 day.
- **S3 state bucket:** versioning on, keep 10 non-current versions.

### 16.6 Budget plan (out of $50)

| Use | Count | Cost |
|---|---|---|
| DEV sessions | 8 × ~$1.90 | ~$15.20 |
| DEMO rehearsals + defence | 3 × ~$3.00 | ~$9.00 |
| Idle (2 months, RDS stopped) | | ~$5.60 |
| Contingency (failed/longer sessions, data transfer, one forgotten night) | | ~$10.00 |
| **Planned total** | | **≈ $40** — leaves ~$10 |

---

## 17. Security review

| Area | Current / planned control | Residual risk and mitigation |
|---|---|---|
| **IAM** | No IAM role creation in the lab → `LabRole` is shared by the cluster, nodes, Lambda, Jenkins, ALB controller and every pod (through IMDS) | **Any compromised pod gets `LabRole` permissions.** 📝 Enable VPC CNI network policies (`enableNetworkPolicy: "true"`) and deny egress to `169.254.169.254` from every pod except the ALB controller, Cluster Autoscaler, CloudWatch agent and organization-service (DynamoDB). IRSA / Pod Identity is the production answer, documented as unavailable |
| Kubernetes access | EKS access entries; `voclabs` = cluster admin | Every lab user assumes the same identity — no per-person RBAC is possible in the lab |
| Network | Private nodes, isolated DB subnets, SGs by reference, only the ALB public | Single NAT; public EKS endpoint if CloudShell VPC mode is denied (IAM-authenticated) |
| Pod-to-pod | 📝 NetworkPolicies: datastores accept traffic only from their client services; business services only from the gateway / named callers | Redis and MongoDB have **no authentication** (🟦) — NetworkPolicies are the compensating control; Redis `requirepass` is a later improvement |
| TLS | ALB HTTPS in DEMO (ACM ⚠️); RDS TLS enforced | DEV plain HTTP → demo accounts only; JDBC certificate verification planned (§13) |
| Secrets | Kubernetes Secrets (EKS encrypts Kubernetes API data at rest by default on recent versions ⚠️ verify); values from SSM Parameter Store SecureString ⚠️ or typed in CloudShell; never in git | 🟦 `.env.prod` in this repository contains real secrets (Resend key, JWT secret, admin password) → **rotate before any AWS deployment**; init SQL password parameterised (§13) |
| Database | `aulara_app NOSUPERUSER NOBYPASSRLS`, RLS forced; master user only in the init Job | One role for all 6 databases — per-service roles would be stricter (later) |
| Images | Trivy fs + image scans, gitleaks (🟦 `Jenkinsfile`); ECR scan on push | Image scan stage is non-blocking for HIGH (exit-code 0) by design |
| Jenkins | Private subnet, no inbound, SSM access, authentication enabled | The local unsecured init script must never be baked into the AWS image |
| Academy resources | Excluded by name and tag from every script | – |

---

## 18. Status of every component

| Component | Status |
|---|---|
| Spring services, outbox/inbox, RLS, JWT, blacklist, rate limits | ✅ (local: Compose + kind, test suites) |
| Kubernetes base manifests, probes, preStop, HPA, ConfigMap config, K8s DNS discovery, init container | ✅ (kind) |
| Prometheus + Grafana dashboards and rules | ✅ (kind, plain stack) — ServiceMonitor / PrometheusRule 🟦 (kube-prometheus-stack not run) |
| DynamoDB audit mirror | ✅ (DynamoDB Local) — real DynamoDB 🟦 |
| Backup / restore / cleanup scripts | ✅ (kind) — EKS mode 📝 |
| Jenkinsfile | 🟦 (declarative lint ✅; never run end-to-end against ECR/EKS) |
| `deploy/k8s/overlays/eks` (ECR images, gp3, Ingress, spreads, PDBs, DEMO replicas, RDS host) | 📝 |
| Terraform (bootstrap, foundation, database, session) | 📝 — no files exist |
| VPC with 6 subnets, NAT, gateway endpoints | 📝 ⚠️ NAT permission |
| ALB controller + Ingress | 📝 ⚠️ IAM through `LabRole` |
| RDS (Single / Multi-AZ), TLS verification | 📝 ⚠️ Multi-AZ, instance classes |
| Container Insights, alarms, SNS, Lambda | 📝 ⚠️ |
| Cluster Autoscaler, HTTPS / ACM, SSM | 📝 ⚠️ |

---

## 19. Mapping to the seven Expected Deliverables

| # | Deliverable | Where it is covered |
|---|---|---|
| 1 | Infrastructure as Code | Terraform bootstrap + foundation + database + session, DEV/DEMO tfvars, feature flags (§4) — 📝 |
| 2 | CI/CD with Jenkins | Private Jenkins EC2, SCM polling, `Jenkinsfile` (build, tests, Trivy, gitleaks, ECR push, rolling deploy, rollback) (§10) — 🟦/📝 |
| 3 | Kubernetes orchestration | EKS, 12 ClusterIP Services + ALB Ingress, probes, rolling updates, HPA, topology spread, PDBs, failure tests (§6–9, §11) — ✅ locally / 📝 on EKS |
| 4 | Observability and alerts | Prometheus + Grafana, PrometheusRule, Container Insights, log retention (§12) |
| 5 | Managed and serverless services | RDS, DynamoDB, S3, ECR, CloudWatch → SNS → Lambda (record + bounded remediation) (§12.3, §13) |
| 6 | Security and FinOps | Private networking, SGs, IMDS policy, TLS, Secrets, cost model, idle and forgotten-resource costs, lifecycle policies, safe cleanup (§2, §15–17) |
| 7 | Documentation and defence | This document, `docs/LOCAL_VALIDATION.md`, `docs/DEPLOYMENT_ROADMAP.md`, measured results from §9.5 |

---

## 20. Open questions to settle in the first lab session (read-only checks first)

1. NAT Gateway and EIP allowed? (else `network_mode = public-nodes`)
2. `LabRole` permissions for the ALB controller (else `ingress_mode = nlb`)
3. RDS: `db.t4g.small` and Multi-AZ allowed?
4. ACM / Route 53 usable with the own domain?
5. SSM Parameter Store and Session Manager usable?
6. CloudShell VPC environments allowed (EKS endpoint restriction)?
7. Container Insights add-on and Cluster Autoscaler permissions?
8. Zone IDs of `us-east-1a` / `b` (avoid `use1-az3`)?
9. Does Academy run t3 instances in *unlimited* or *standard* credit mode?
10. Can the RDS master create a `BYPASSRLS` role (for `pg_dump`)?
