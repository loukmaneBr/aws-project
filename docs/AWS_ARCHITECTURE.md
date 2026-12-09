# Aulara on AWS — Architecture, capacity, security and FinOps plan (revision 7)

> Target: **Amazon EKS** on **AWS Academy Learner Lab**, region `us-east-1`, total credit **$50**, sessions of
> ~4 hours. Revision 2 replaced the first design (public worker nodes, NLB, two Terraform roots). **Revision 3
> implements and locally validates the reliability work** (replica-safe outbox and jobs, Redis Sentinel,
> RabbitMQ quorum cluster, revocation-state persistence, safe teardown, RDS procedures) — see **§21**.
>
> **Revision 4 adds the Terraform (4 layers) and the EKS overlays with HTTPS through ACM and Namecheap DNS** —
> see **§22**. **Revision 5 makes Jenkins the only CI/CD path in DEV and DEMO** (build, test, scan, push of the
> nine images to ECR, deployment to EKS, with image reuse and a self-starting first deployment) — see **§23**.
> **Revision 6 removes Redis Sentinel and RDS Multi-AZ**: DEMO now runs one password-protected Redis pod
> (component `redis-auth`) and a Single-AZ RDS instance, like DEV. The Sentinel and Multi-AZ passages kept in
> §21 (validation history) describe the previous design.
> **Revision 7 runs every workload in one AZ (us-east-1b, the AZ of RDS)**: EKS nodes, Jenkins and the NAT
> Gateway (`workload_az` in `terraform/session`). The VPC keeps its subnets in two AZs only because AWS requires
> them for the EKS control plane, the ALB and the DB subnet group; nothing of ours runs in us-east-1a.
> Nothing has been applied: no AWS resource has been created and nothing has run on AWS.
> Every figure marked *estimate* must be confirmed during the first lab sessions.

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

**Revision 3 (implemented, validated on kind — details §21):**

| # | Before | After |
|---|---|---|
| 9 | Outbox drained without row locking (duplicates with 2 pods) | `FOR UPDATE SKIP LOCKED` claim in one transaction — each event published once |
| 10 | 9 `@Scheduled` business jobs unlocked | ShedLock on PostgreSQL — one pod runs each job |
| 11 | Redis single instance in every environment — API-wide SPOF (fail-closed) | Single instance in DEV and DEMO, AOF on PVC; DEMO requires a password (AUTH) — rev. 6 removed Sentinel |
| 12 | RabbitMQ single broker, classic queues | DEV single; **DEMO optional 3-member cluster with quorum queues** (switch `AULARA_MESSAGING_QUEUE_TYPE`) |
| 13 | Redis revocation state lost at every teardown | Backed up / restored with absolute expiries |
| 14 | `cleanup.sh`: backup → delete | Freeze deploys → pin autoscaling → block traffic → freeze jobs → drain outbox + queues → **verified** backup → delete; abort restores service |
| 15 | RDS lifecycle described only | `rds-lifecycle.sh` (start/stop/7-day guard/snapshot/restore/endpoint) |

---

## 1. Environments — one codebase, three targets

| | LOCAL | DEV (training) | DEMO (final presentation) |
|---|---|---|---|
| Cost | $0 | **target ≤ $2.50 / 4 h** (estimate ≈ $2.10 with Jenkins) | **target ≤ $5.00 / 4 h** (estimate ≈ $3.15) |
| Runtime | Docker Compose ✅ and kind ✅ | EKS 1.37 | EKS 1.37 |
| Worker nodes | 1 kind node (Docker Desktop 7.6 GB) | 2 × t3.large, all in us-east-1b | 3 × t3.large, all in us-east-1b |
| PostgreSQL | pod (`postgres-0`) / compose container | RDS **Single-AZ** | RDS **Single-AZ** |
| Ingress | `kubectl port-forward` / nginx | ALB (HTTP; HTTPS optional) | ALB with **HTTPS** (ACM + own domain) ⚠️ |
| Replicas | 1 each | 1 each; gateway HPA 1–5 | frontend 2, gateway 2 (HPA 2–5), user-service 2, others 1 |
| Monitoring | Prometheus + Grafana ✅ | Prometheus + Grafana, basic CloudWatch | + Container Insights, alarms, SNS → Lambda → DynamoDB + S3 |
| Jenkins | local container (`jenkins/`) ✅ lint | **every session** — the only path to ECR and EKS (§23) | **every session** — the only path to ECR and EKS |
| Cluster Autoscaler | – | off | optional, **max 4 nodes** ⚠️ |

Single Terraform code base; the environment is selected by `environments/dev.tfvars` or `environments/demo.tfvars`
(📝 planned). Expensive or uncertain parts are **feature flags**: `enable_jenkins`, `enable_container_insights`,
`enable_alerting`, `enable_https`, `enable_cluster_autoscaler`, `network_mode`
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
    subgraph AZb["us-east-1b — all workloads"]
      pubB["Public B 10.0.2.0/24<br/>ALB node · NAT Gateway (session)"]
      appB["Private app B 10.0.12.0/24<br/>EKS nodes · pods · Jenkins"]
      dbB["Isolated DB B 10.0.22.0/24<br/>RDS instance (Single-AZ)"]
    end
    subgraph AZa["us-east-1a — subnets only (AWS requirement)"]
      pubA["Public A 10.0.1.0/24<br/>ALB node"]
      appA["Private app A 10.0.11.0/24<br/>EKS control-plane ENIs only"]
      dbA["Isolated DB A 10.0.21.0/24<br/>DB subnet group member (unused)"]
    end
    s3ep["S3 gateway endpoint (free)"]
    ddbep["DynamoDB gateway endpoint (free)"]
  end
  internet --> igw --> pubA & pubB
  appB -- "0.0.0.0/0 via NAT (session only)" --> pubB
  appB --> s3ep & ddbep
  appB -- "5432" --> dbB
```

| Subnet | CIDR | Usable IPs | Route table | Hosts |
|---|---|---|---|---|
| Public A / B | 10.0.1.0/24, 10.0.2.0/24 | 251 each | `0.0.0.0/0 → IGW` | ALB (≥ 8 free IPs required per subnet), NAT Gateway (B only) |
| Private app A / B | 10.0.11.0/24, 10.0.12.0/24 | 251 each | `0.0.0.0/0 → NAT` **only during a session**; S3 + DynamoDB prefix lists → gateway endpoints | B: EKS nodes, all pods (VPC CNI), Jenkins · A and B: EKS control-plane ENIs |
| Isolated DB A / B | 10.0.21.0/24, 10.0.22.0/24 | 251 each | **local only** — no IGW, no NAT | RDS instance in B (Single-AZ; the subnet group must span both AZs) |

**AZ choice (rev. 7): one AZ for every workload.** The EKS nodes, Jenkins and the NAT Gateway all run in
`workload_az = us-east-1b` (`terraform/session`), the AZ where `aulara-db` already runs; `db_availability_zone`
(`terraform/database`) pins RDS there and `rds-lifecycle.sh restore` recreates it there (`RDS_AZ`). Nothing
crosses AZs between the nodes, the NAT, Jenkins and RDS. Choosing us-east-1a instead would have replaced the
RDS instance. The VPC still has subnets in `us-east-1a` + `us-east-1b` because AWS requires two AZs for the EKS
control plane, the ALB and the DB subnet group; nothing of ours runs in us-east-1a. AZ *names* map to different
physical zones per account and the EKS control plane does not support the zone ID `use1-az3` — check
`aws ec2 describe-availability-zones` (zone IDs) before changing the AZs.

**Subnet capacity check (VPC CNI):** every pod gets a VPC IP, except host-network pods (aws-node, kube-proxy,
node-exporter). With the default `WARM_ENI_TARGET=1`, a t3.large reserves 24–36 IPs (2–3 ENIs × 12). Worst
case DEMO (rev. 7, every node in app subnet B): 3 nodes + 1 replacement node = 4 × 36 = 144 IPs + ~4
control-plane ENIs ≈ 148 out of 251.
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
| **A. 1 NAT Gateway (AZ b, the workload AZ)** — *chosen* | $0.18 + $0.045/GB processed + EIP $0.02 | Nodes private; one resource to create/destroy; no cross-AZ egress traffic | Single point of failure for egress; it shares AZ b with every workload, so an AZ-b loss is a full outage anyway |
| B. 1 NAT per AZ | $0.36 + data + 2 EIPs | AZ-independent egress | Doubles NAT cost; useless while every workload runs in one AZ |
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
| HTTPS | none | ACM certificate for `app.<own domain>` validated by CNAME records added **manually at Namecheap** (no Route 53, no Namecheap API — §22). ACM **cannot** issue for `*.elb.amazonaws.com` |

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
├── (scripts/aws/bootstrap-buckets.sh — AWS CLI: state + backups buckets; see §24)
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
| **bootstrap** (AWS CLI script, §24) | S3 state bucket (`aulara-tfstate-<account>`) and backups bucket (`aulara-backups-<account>`): versioning, SSE-S3, Block Public Access, bucket policy denying non-TLS access, lifecycle | Once (idempotent) | ~$0 |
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
| | mongodb-0 | StatefulSet | 1 | 1 |
| | redis (single instance; password-protected in DEMO — rev. 6) | StatefulSet | 1 | 1 |
| | rabbitmq (DEV single; DEMO 3-member quorum cluster — rev. 3, **optional**) | StatefulSet | 1 | **3** (1 if disabled) |
| | *subtotal* | | **12** | **19** (17 without the RabbitMQ cluster) |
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
| **Total (steady state)** | | | **31** | **52** (50 without the RabbitMQ cluster) |

Init containers are **not** pods (organization-service's `wait-for-registry-consumers` runs inside its pod).
`config-server`, `discovery-server`, `postgres` and DynamoDB Local are **not deployed** on EKS.

**Temporary / peak pods**

| Situation | DEV | DEMO |
|---|---|---|
| Gateway HPA at maximum (5) | +4 → 35 | +3 → 55 |
| Rolling update — `Jenkinsfile` now rolls **one deployment at a time** (rev. 3 ✅ change) | +1 surge pod → 32 | +1–2 → 54 |
| Teardown SQL helper on EKS (`pg_sql` throwaway `psql` pod, seconds) | +1 | +1 |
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
| mongodb 256 Mi / 100 m | 256 Mi | 100 m | 256 Mi | 100 m |
| redis: 64 Mi / 50 m (DEV and DEMO) | 64 Mi | 50 m | 64 Mi | 50 m |
| rabbitmq: 256 Mi / 100 m per member (DEMO 3 members, optional) | 256 Mi | 100 m | 768 Mi | 300 m |
| Monitoring stack (Prometheus 512 Mi …) | ~960 Mi | ~300 m | ~1,000 Mi | ~320 m |
| kube-system (incl. ALB controller, metrics-server, CA) | ~750 Mi | ~700 m | ~1,400 Mi | ~1,250 m |
| CloudWatch agent + Fluent Bit (requests overridden to ~100 m / 128 Mi per agent) | – | – | ~500 Mi | ~500 m |
| **Total requests** | **≈ 6.2 GiB** | **≈ 2.2 vCPU** | **≈ 8.9 GiB** | **≈ 4.0 vCPU** |
| **Allocatable** | 14.0 GiB | 3.86 vCPU | 21.0 GiB | 5.79 vCPU |
| **Utilisation of allocatable** | 44 % | 57 % | 42 % | 70 % (66 % without the RabbitMQ cluster) |

Memory **limits** of the application alone add up to ~8.3 GiB (DEV) — overcommitted relative to requests, which
is normal; the JVMs are capped at 65 % of their limit (`MaxRAMPercentage=65`), so the heap stays ≤ ~585 MiB.

**Measured real usage (✅ `kubectl top`, kind, idle after seeding, 2026-11-30):**

| Pod | Memory | CPU |
|---|---|---|
| organization / user / session / subscription / payment / course | 395 / 380 / 369 / 366 / 365 / 358 MiB | 3–7 m |
| api-gateway / notification | 281 / 276 MiB | 3–4 m |
| rabbitmq / mongodb / redis / frontend | 151 / 115 / 6 / 16 MiB | 112 / 6 / 6 / 1 m |
| **Application total (DEV topology, no postgres pod)** | **≈ 3.1 GiB** | **< 0.2 vCPU** |

Every Spring service runs at **70–77 % of its 512 MiB request** — requests are realistic, not inflated. CPU is
near zero at rest; requests (100 m) cover startup bursts only through t3 credits. RabbitMQ is the only
datastore with noticeable idle CPU (Erlang schedulers, ~110 m per member) — relevant for the 3-member cluster.

### 8.3 Failure capacity

| Scenario | DEV (2 nodes) | DEMO (3 nodes) |
|---|---|---|
| One node lost | Survivor: 7.0 GiB / 1.93 vCPU allocatable vs ~6.0 GiB / ~2.0 vCPU of non-DaemonSet requests → **CPU over-committed: some pods stay Pending** until the replacement node joins (~3–5 min) | Survivors: 14 GiB / 3.86 vCPU vs ~8.6 GiB / ~3.6 vCPU → fits at **93 % CPU** with both HA datastores, **88 %** with Redis HA only |
| Lost node held a StatefulSet | Rev. 7: every node is in AZ b, so the pod moves to a surviving node and its EBS volume (zonal, AZ b) reattaches there (~1–2 min detach/attach). **DEMO Redis/RabbitMQ:** the other members keep serving (Sentinel promotes a replica; quorum queues keep a majority) | same |
| Rolling update (one deployment at a time) + HPA at 5 | 7.8 GiB / 2.7 vCPU → fits | 10.9 GiB / 4.6 vCPU → fits |

**Capacity decision (rev. 3).** Both HA datastores fit in 3 × t3.large at steady state (70 % of allocatable CPU
by requests, ~45 % of memory; real CPU use is far lower — see the measurements above). The tight case is a
**node failure**: with both clusters the survivors are 93 % reserved, leaving almost no room for HPA scale-out.
Therefore:
1. **Redis is a single instance in DEMO too (rev. 6)** — a Redis outage rejects authenticated requests (fail-closed) until the pod restarts.
2. **No RabbitMQ cluster**: the optional `components/rabbitmq-cluster` / `eks-demo-mq` variant was never
   deployed on AWS and has been removed from the repository. A broker outage only **delays** events — the
   outbox retains them and nothing is lost.
3. If CPU requests block scheduling, the first lever is the CloudWatch agent requests (≈ 500 m in total), not
   the application.

DEV is **not** fault-tolerant (accepted for training). Jenkins now rolls deployments **one at a time** (✅
`Jenkinsfile`); every Deployment should use `maxSurge: 1, maxUnavailable: 0` (📝 eks overlay).

### 8.4 IP consumption
≈ 24–36 IPs per node (VPC CNI warm pool) → DEV ≈ 60, DEMO ≈ 90 IPs, all in private app subnet B since rev. 7
(≈ 36 % of the /24).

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
| frontend, api-gateway, user-service (DEMO, 2 replicas) | `topologySpreadConstraints` on `topology.kubernetes.io/zone`, maxSkew 1 | **soft** (`ScheduleAnyway`) | Rev. 7: every node is in one zone, so this constraint is always met and the hostname anti-affinity below does the spreading; kept so a second AZ needs no manifest change |
| same | `podAntiAffinity` on `kubernetes.io/hostname` | **soft** (preferred) | Replicas on different nodes when possible; never blocks recovery |
| same | `PodDisruptionBudget minAvailable: 1` | – | Node drains / upgrades keep one copy serving |
| single-replica Deployments | **no PDB** | – | A `minAvailable: 1` PDB on one replica blocks node drains forever |
| StatefulSets | gp3 StorageClass with `volumeBindingMode: WaitForFirstConsumer` | – | EBS created in the AZ where the pod was first scheduled |
| any | no `nodeSelector` / manual pinning | – | Let the scheduler place pods |

### 9.3 Which services can safely run 2 replicas

Revision 3 made every service **replica-safe** (✅ implemented and tested):
- **Outbox:** `OutboxRepublisher` claims rows with `SELECT … FOR UPDATE SKIP LOCKED` inside one transaction
  (claim → publish → await confirms → mark SENT → commit). Test: two concurrent drainers over 300 events on
  PostgreSQL 17 publish each event **exactly once** (the same test fails on the old code). Publisher confirms,
  bounded retries, FAILED parking, DLQ and idempotent inboxes are unchanged.
- **Scheduled jobs:** ShedLock (PostgreSQL table `shedlock`, DB clock, `lockAtLeastFor = 5 min`) on all 9
  business jobs. Test: 4 concurrent firings + a late one run the dunning job **once**.

| Service | `@Scheduled` jobs | Replicate in DEMO? |
|---|---|---|
| user-service | refresh-token purge, import purge (idempotent deletes) | **Yes (2)** — on the login path of every demo |
| organization-service | dunning, renewal invoices, trial expiry / reminder, purges, usage reconciliation — **now locked** | **Safe**; 1 by default (each replica = +512 Mi / +100 m), 2 if the rehearsal shows spare capacity |
| session-service | session generation — **now locked** | Safe; 1 by default |
| subscription-service | expiry / renewal scheduler — **now locked** | Safe; 1 by default |
| course, payment, notification | outbox only (now claim-safe) | Safe; 1 by default |

The limiting factor for more replicas is now **capacity** (§8.3) and **database connections**, not correctness.

**Database connections:** no Hikari pool size is configured → default **10 per pod**. DEMO = 9 Postgres-using
pods × 10 = 90 connections, plus rolling-update surge. A `db.t4g.micro` (~1 GiB) allows roughly 80–110
connections → **too tight**. Plan: `db.t4g.small` (~2 GiB, ~200 connections) and/or `maximumPoolSize: 5`.

### 9.4 Dependency graph and single points of failure

```mermaid
flowchart LR
  ALB --> FE[frontend ×2]
  ALB --> GW[api-gateway ×2]
  GW --> R[(Redis, 1 pod, AUTH)]
  GW --> US[user-service ×2]
  US --> R
  US --> PG[(RDS)]
  US --> OS[organization ×1]
  OS --> PG
  GW --> OTHER[course / session / subscription / payment ×1]
  OTHER --> PG
  OTHER --> MQ[(RabbitMQ ×3 quorum, optional)]
  MQ --> NS[notification ×1] --> MG[(MongoDB ×1)]
  NS --> RESEND[Resend via NAT]
```

| Component | DEMO replicas | Failure impact | Recovery | Remaining limitation |
|---|---|---|---|---|
| ALB | AWS-managed; subnets in 2 AZs (AWS requirement), targets in AZ b | – | AWS | – |
| frontend / gateway | 2 | none if one pod / node fails | Service routes to survivor; Deployment recreates | – |
| **Redis** | 1 pod in DEV and DEMO (DEMO: AUTH) | Blacklist checks are **fail-closed** (`aulara.auth.revocation.fail-closed=true`, kept): while no primary is reachable every authenticated request is rejected | Pod restart by the StatefulSet ~10–30 s (AOF on PVC) | SPOF (accepted): fail-closed until the pod is back |
| RabbitMQ | DEV 1 · DEMO 3 (optional) | Without the cluster: no event loss (outbox keeps rows `PENDING`), events **delayed**. With it: quorum queues keep serving with 2 of 3 members | Quorum leader election; clients reconnect through the `rabbitmq` Service | A majority (2) must survive; with the cluster disabled, unconsumed messages live on one zonal volume |
| MongoDB | 1 | Notifications unavailable; core flows unaffected | Pod restart | zonal — still a SPOF for notifications only |
| organization / session / subscription | 1 (replica-safe since rev. 3) | Their features unavailable for ~30–60 s (JVM start) | Deployment recreates the pod | Capacity, not correctness, limits replication |
| RDS | Single-AZ (DEV and DEMO) | Outage until AWS restarts the instance (or a snapshot restore) | Hikari reconnects | SPOF (accepted, cost) |
| NAT Gateway | 1 | No e-mail, no image pulls, no Jenkins → GitHub; running pods keep serving | Re-create (session Terraform) | In AZ b, like every workload |
| EKS control plane | AWS HA | Running pods keep serving | AWS | – |

### 9.5 Failure types and the test plan (Redis, RabbitMQ and teardown scenarios executed on kind — §21; the rest on EKS)

| Failure | How to inject | What to measure |
|---|---|---|
| Container crash | `kubectl exec … kill 1` | restart time, failed requests (k6) |
| Pod loss | `kubectl delete pod` (gateway, user-service) | 5xx count, p95 latency, recovery time |
| Node loss | `kubectl drain` / terminate one EC2 | rescheduling time, Pending pods, error rate |
| AZ loss | rev. 7: every workload is in AZ b — an AZ-b loss is a full outage (accepted, cost); recreate the session in another AZ (`workload_az`, RDS restore with `RDS_AZ`) | recovery time |
| Database | `aws rds reboot-db-instance --force-failover` (Multi-AZ) | failover time, failed transactions |
| Messaging | DEMO: delete the quorum leader pod; DEV: scale `rabbitmq` to 0 for 2 min | leader re-election, messages kept, outbox backlog, duplicates — **kind: leader re-elected in 3 s, 0 messages lost** |
| Redis | DEMO: hang the primary (`CLIENT PAUSE`); DEV: scale `redis` to 0 | failover time, rejected requests — **kind: promotion + 4 rejected requests over ~25 s** |
| Network | remove the NAT route | which features degrade (e-mail, pulls) |

Already measured locally ✅: rolling update **0 failed / 156 requests** with `preStop: sleep 5` (kind,
kube-proxy). **No zero-downtime or HA claim is made for AWS until these tests run there.**

---

## 10. Jenkins (Deliverable #2)

| | Plan |
|---|---|
| Instance | **t3.medium** (4 GiB; $0.042/h). t3.small (2 GiB) cannot run Maven + Testcontainers + Docker builds of 9 images. Add 4 GiB swap; 40 GB gp3 root. Measure: if `mvn verify` + image builds exceed ~25 min, use t3.large for build-heavy sessions |
| Placement | **Private app subnet B** (`workload_az`, us-east-1b, with the nodes and RDS), no public IP, SG with **no inbound rule** |
| Admin UI | **SSM Session Manager port forwarding** (`AWS-StartPortForwardingSession` → localhost:8080) ⚠️ needs SSM permissions on `LabRole`; fallback: public IP with 8080 open to the operator's /32 only |
| Image | Built on the instance from `jenkins/plugins.txt` + the agent toolchain — **without** `init.groovy.d/00-local-unsecured.groovy` (local only). Configured as code from `jenkins/casc/aulara.yaml`: local user `admin` (password in SSM `/aulara/jenkins/admin-password`, generated at the first boot), GitHub token credential (SSM `/aulara/jenkins/github-token`), job `aulara` — no setup wizard, nothing to recreate by hand each session (§23) |
| GitHub trigger | A private Jenkins cannot receive webhooks. **Chosen: SCM polling `H/2 * * * *`** (outbound only, ≤ 2 min latency). Alternatives rejected: public webhook endpoint (exposes Jenkins), third-party relays such as smee.io (sends repository events through a third party), ALB rule restricted to GitHub hook IP ranges (possible but couples Jenkins to the app ALB) |
| AWS access | `LabInstanceProfile` → ECR push, EKS deploy through the **private** endpoint (access entry for `LabRole`). No keys stored |
| Lifecycle | session layer, `enable_jenkins = true` in **both** DEV and DEMO: created by every `apply`, destroyed by every `destroy`. Its first SCM poll starts the build that deploys the session. Optional persistent 30 GB cache volume (Maven repository, Docker layers, Trivy DB) in foundation, pinned to AZ b (`workload_az`): +$2.40/month, saves ~10 min per session (not implemented) |
| Deploy behaviour | ✅ images tagged with the git commit and **reused** from ECR when all nine exist; empty cluster → full deployment (`deploy-eks.sh`, secrets from SSM `/aulara/<env>/`); running cluster → **one deployment at a time** (§8.1); `FULL_DEPLOY` re-applies the overlay |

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
| Multi-AZ | Off in DEV and DEMO (rev. 6): `multi_az = false` in `terraform/database/main.tf` |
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
to be confirmed. `scripts/aws/backup.sh` (rev. 3 ✅) dumps Postgres only when the in-cluster `postgres-0` exists; on
EKS it records "RDS" and, with `RDS_SNAPSHOT=1`, takes a manual snapshot.

**Procedures — `scripts/aws/rds-lifecycle.sh` (✅ written; guards tested locally; ⚠️ AWS calls not executed):**

| Command | Use |
|---|---|
| `start` / `stop` | Session start/end; `stop` tags `aulara:stopped-at`, `status` prints the auto-start date (stop + 7 days) |
| `ensure-stopped` | Re-stop an instance AWS auto-started (run at session end and before day 7) |
| `snapshot [id]` | Manual snapshot before risky changes or a teardown |
| `delete-with-snapshot` | Gap > 7 days: final snapshot + delete (`RDS_DELETE_CONFIRM=yes`) |
| `restore [snapshot]` | Re-create `aulara-db` from the latest final snapshot with the **same identifier** (same hostname), then `terraform plan` in the database layer to confirm no drift |
| `endpoint` | Reads the **actual** endpoint after a start/restore and writes `.aws-session/rds.env` (`POSTGRES_HOST`, `POSTGRES_PORT`) for the EKS overlay — never hard-coded |

---

## 14. Backup and recovery between sessions

| Data | Where it lives on EKS | Survives teardown? | Plan |
|---|---|---|---|
| PostgreSQL (6 DBs) | RDS | **Yes** | Automated backups + snapshots |
| MongoDB (notifications) | PVC (zonal EBS, deleted with the namespace) | No | 🟦 `backup.sh`: `mongodump` → `kubectl cp` → S3 (`S3_BUCKET`); `restore.sh` next session |
| RabbitMQ messages | PVC | No | **Drain before teardown** (§15 step 2): block new traffic, wait until every queue shows 0 messages, export any DLQ messages to S3 as JSON. Queues/exchanges need no backup — the services re-declare them at startup. Events not yet confirmed by the broker stay in the Postgres outbox (`PENDING`) and are republished next session |
| Redis — JWT revocations (`aulara:jwt:blacklist:*`, `aulara:user:deactivated:*`) | PVC | No | ✅ **Backed up and restored** (rev. 3, `redis-state.sh`): key, value and **absolute expiry** (PEXPIRETIME → `SET … NX PXAT`); expired entries skipped; restored **before** the gateway takes traffic; works against the Sentinel primary. Access tokens live 1 h, but a teardown/restore inside that hour (e.g. a failed session restarted) would otherwise silently re-validate revoked tokens. Fail-closed policy unchanged. Rate-limit / lockout counters are intentionally not kept |
| Prometheus data | PVC | No | Accepted; dashboards and rules are in git |
| Jenkins | EC2 | No (optional cache volume) | Configuration in git (`jenkins/`, `Jenkinsfile`) |
| DynamoDB, S3, ECR | AWS managed | **Yes** | – |

**Restore order (next session):** RDS start → session `apply` → add-ons + ALB controller → datastores →
`restore.sh` (MongoDB) → application → health checks → smoke test.

---

## 15. Session lifecycle and safe cleanup

### 15.1 Start (target ≈ 30–35 min)
1. Check RDS status; start it if stopped (5–10 min, runs in parallel).
2. `terraform apply -var-file=environments/<env>.tfvars` in `session/` (EKS ≈ 12–15 min + nodes ≈ 3–5 min);
   Jenkins boots in parallel (image build ≈ 8–10 min) and its first poll starts a build: it reuses the ECR images
   of the current commit or builds/tests/pushes them (≈ 20–25 min on t3.medium), then waits for step 3.
3. `install-cluster-addons.sh`: ALB controller, kube-prometheus-stack (+ CA in DEMO).
4. **Jenkins** deploys: secrets from SSM Parameter Store `/aulara/<env>/`, RDS init, overlay, rollouts, ALB name
   (update the Namecheap CNAME).
5. Restore MongoDB; smoke test through the ALB.

### 15.2 Shutdown sequence — `scripts/aws/cleanup.sh` (✅ rev. 3; phases A–B validated on kind)

| Phase | Step | Action | Why |
|---|---|---|---|
| – | 0 | `CLEANUP_CONFIRM=yes` required; `DRY_RUN=1` prints the plan; context + namespace logged | Never act on the wrong cluster |
| **A — reversible** | 1 | **Freeze deployments**: namespace annotation `aulara.io/deploy-freeze` — the `Jenkinsfile` Deploy/Rollback stages refuse to run; optional Jenkins quiet-down (`JENKINS_URL/USER/TOKEN`) | No rollout during the drain |
| | 2 | **Disable autoscaling**: HPAs pinned (min = max = current); `cluster-autoscaler` scaled to 0 | Nothing scales during the drain |
| | 3 | **Block incoming traffic**: frontend + api-gateway → 0 (ALB answers 503) | No new writes |
| | 4 | **Stop scheduled producers**: hold all 9 ShedLock job locks (`aulara-maintenance-freeze`, DB clock, 6 h) | No job emits new events |
| | 5 | **Drain**: outbox `PENDING` = 0 in the 3 outbox DBs **and** every queue except the DLQ empty (`DRAIN_TIMEOUT`, 600 s) | No event in flight is lost |
| **B — verified backup** | 6 | `backup.sh` + `verify-backup.sh`: Mongo (test restore + count), Redis revocations, DLQ export, Postgres (kind) / RDS snapshot, SHA256SUMS, encrypted S3 copy compared file by file | **Any failure in A or B aborts and restores service** (HPAs, replicas, autoscaler, locks, freeze) — nothing is deleted |
| **C — destructive** | 7 | Delete `Ingress` → wait until the controller removed every ALB tagged for the cluster | Otherwise orphaned ALBs keep billing |
| | 8 | Delete namespaces `aulara`, `monitoring`; wait for PVs (EBS) to be released | CSI deletes the volumes |
| | 9 | `terraform destroy` session (`TERRAFORM_DESTROY=1`) | EKS, nodes, Jenkins, **NAT Gateway, EIP, NAT route**, alarms, log groups |
| | 10 | `RDS_ACTION=stop` (or `snapshot-delete` for > 7 days) | – |
| | 11 | Verify (`AWS_VERIFY=1`): no `Project=aulara` NAT GW / EIP / LB / TG / volume / instance / cluster; RDS status | Lab-owned resources are never queried or touched |

`QUIESCE_ONLY=1` runs phases A + B and then restores service — a safe rehearsal of the drain and backup.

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
| NAT data (~6 / ~7 GB incl. Jenkins: Maven/npm dependencies, base images, Trivy DB; ECR layers bypass via S3 endpoint) | 0.27 | 0.32 |
| Public IPv4 (NAT EIP + 2 ALB IPs) | 0.06 | 0.06 |
| ALB (+ ~1 LCU) | 0.12 | 0.14 |
| EBS (node roots + PVCs, prorated) | 0.02 | 0.03 |
| RDS (4.5 h incl. start/stop) | 0.15 | 0.29 (Multi-AZ) |
| Jenkins t3.medium + 40 GB (4 h, every session) | 0.18 | 0.18 |
| Container Insights + logs | – | 0.30 |
| CPU credits surplus, cross-AZ traffic, Lambda/SNS/DynamoDB, alarms | 0.05 | 0.15 |
| Cluster Autoscaler extra node (1 h, if triggered) | – | 0.08 |
| **Total** | **≈ $2.10** | **≈ $3.13** |
| Overrun to 5 h | ≈ $2.55 | ≈ $3.85 |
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
| **Whole DEV stack** (with Jenkins) | ≈ $0.43 | ≈ $10.30 | ≈ $72 | – |
| **Whole DEMO stack** | ≈ $0.60 | ≈ $14.40 | ≈ $100 | – |

**A forgotten DEMO stack consumes the entire remaining credit in 2–3 days** — even with the nodes stopped by the
lab (≈ $0.26/h for EKS + NAT + ALB + IPs + RDS). Guardrails (📝): end-of-session verification step (§15 step 9);
optional free "janitor" Lambda on a schedule that e-mails via SNS when an `aulara` session resource is older than
5 hours (alert only, no deletion); AWS Budgets alert ⚠️ if available in the lab.

### 16.5 Lifecycle policies (📝 foundation)
- **ECR:** keep the **5** most recent tagged images per repository (git-commit tags pushed by Jenkins), expire untagged images
  after **1 day**, scan on push (basic, free).
- **S3 backups bucket:** `backups/` expire after **30 days**; `incidents/` after **90 days**; non-current versions
  after **7 days**; abort incomplete multipart uploads after 1 day.
- **S3 state bucket:** versioning on, keep 10 non-current versions.

### 16.6 Budget plan (out of $50)

| Use | Count | Cost |
|---|---|---|
| DEV sessions | 8 × ~$2.10 | ~$16.80 |
| DEMO rehearsals + defence | 3 × ~$3.15 | ~$9.45 |
| Idle (2 months, RDS stopped) | | ~$5.60 |
| Contingency (failed/longer sessions, data transfer, one forgotten night) | | ~$10.00 |
| **Planned total** | | **≈ $42** — leaves ~$8 |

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
| Replica-safe outbox (`SKIP LOCKED`) and ShedLock on 9 jobs | ✅ (Testcontainers PostgreSQL 17 + kind) |
| Redis Sentinel component (DEMO) | ✅ (kind: failover, revocations survive, Spring/Lettuce follows the new primary) |
| RabbitMQ 3-member quorum cluster component (DEMO, optional) | ✅ (kind: member loss, leader loss, 0 messages lost) |
| Revocation-state backup/restore, DLQ export/republish, verified backups | ✅ (kind) |
| `cleanup.sh` phases A–B (quiesce, drain, verified backup, abort + rollback) | ✅ (kind) — phase C AWS steps 🟦 |
| `rds-lifecycle.sh` | 🟦 (guards tested; AWS calls never executed) |
| `rabbitmq-queue-migration.sh` (in-place classic → quorum) | ✅ (kind, after two fixes found by the run — §21) |
| Jenkinsfile (image reuse, initial + rolling deploy, deploy freeze) and Jenkins configuration as code | ✅ lint + JCasC controller + stubbed pipeline runs (§23); 🟦 never run against ECR/EKS |
| `cleanup.sh` → fresh deploy → `restore.sh` session loop | ✅ (kind, including the destructive namespace phase) |
| EKS overlays `eks-dev`, `eks-demo`, `eks-demo-mq` (ECR images, gp3, ALB Ingress + HTTPS, spreads, PDBs, DEMO replicas, RDS host) | ✅ rendered + server dry-run accepted on kind (§22); 🟦 never applied to EKS |
| Terraform (foundation, database, session) + `bootstrap-buckets.sh` | ✅ `fmt` + `validate` (§22, §24); bootstrap run in the lab hit the SCP → replaced by the CLI script (§24) |
| RDS init Job (`db-init`) | ✅ tested twice on kind against PostgreSQL 17 with a non-superuser master |
| VPC with 6 subnets, NAT, gateway endpoints | 📝 ⚠️ NAT permission |
| ALB controller + Ingress | 📝 ⚠️ IAM through `LabRole` |
| RDS (Single / Multi-AZ), TLS verification | 📝 ⚠️ Multi-AZ, instance classes |
| Container Insights, alarms, SNS, Lambda | 📝 ⚠️ |
| HTTPS: ACM certificate (foundation) validated by Namecheap CNAMEs, ALB 443 + HTTP→HTTPS redirect | 🟦 written and validated locally (§22); ⚠️ ACM permission in the lab |
| Cluster Autoscaler, SSM | 🟦 (optional, scripted) ⚠️ |

---

## 19. Mapping to the seven Expected Deliverables

| # | Deliverable | Where it is covered |
|---|---|---|
| 1 | Infrastructure as Code | Terraform bootstrap + foundation + database + session, DEV/DEMO tfvars, feature flags (§4) — 📝 |
| 2 | CI/CD with Jenkins | Private Jenkins EC2 in every session, configured as code, SCM polling, `Jenkinsfile` (build, tests, Trivy, gitleaks, ECR push with reuse, initial + rolling deploy, rollback) — the only CI/CD path (§10, §23) — 🟦 |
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

---

## 21. Revision 3 — implementation and local validation results

Everything below ran on **kind** (1 node, Docker Desktop 7.7 GB, Kubernetes 1.37) and **Testcontainers**
(PostgreSQL 17, RabbitMQ 3.13). Nothing ran on AWS; no AWS API was called (the AWS CLI is not even installed on
the workstation).

### 21.1 Application changes

| Change | Where | Evidence |
|---|---|---|
| Outbox claim `SELECT … FOR UPDATE SKIP LOCKED` in one transaction (claim → publish → confirms → mark SENT) | `aulara-common` `OutboxRepublisher` | `OutboxReplicaConcurrencyTest`: 2 concurrent drainers, 300 events → each published **exactly once**; the same test **fails on the old code** (duplicates) |
| ShedLock 7.11.0, table `shedlock` (org V19, session V18, subscription V15), DB clock, `lockAtLeastFor = 5 min` on 9 jobs | 3 services | `SchedulerLockIntegrationTest`: 4 concurrent + 1 late firing → job body ran **once** |
| Quorum switch: `aulara.messaging.queue-type` (`AULARA_MESSAGING_QUEUE_TYPE`, default `classic`) applies `x-queue-type=quorum` to every durable shared queue, including queues inside a `Declarables` bean | `aulara-common` `QueueTypeBeanPostProcessor` | unit + Spring-context tests; on kind **29/29 queues quorum** |
| Redis Sentinel mode by configuration only (`SPRING_DATA_REDIS_SENTINEL_*`, password) | component | gateway + user-service follow failovers (below) |
| Pre-existing test regression fixed (`GatewayRouteTableTest`, broken since routes became `${GW_URI_X:…}` in P1) | api-gateway test | — |
| **Full suite: 565 tests, 0 failures** (+ the new common tests: 96 in `aulara-common`) | all modules | `./mvnw verify` |

### 21.2 Kubernetes changes

| Item | Content |
|---|---|
| `deploy/k8s/components/redis-sentinel` | 3-pod StatefulSet (redis + sentinel sidecar), headless Service, PDB `minAvailable: 2`, soft anti-affinity + zone spread, AUTH via Secret, primary discovery script (a restarted former primary rejoins as replica) |
| `deploy/k8s/components/rabbitmq-cluster` | 3 members (classic_config peer discovery, Erlang cookie Secret, `pause_minority`, quorum membership reconciliation), headless Service, PDB `minAvailable: 2`, `AULARA_MESSAGING_QUEUE_TYPE=quorum` |
| `deploy/k8s/overlays/local-ha` | local-full + both components (kind validation); the future EKS DEMO overlay includes the same components |
| `config-repo/application.yml` (+ K8s snapshot) | `aulara.messaging.queue-type: ${AULARA_MESSAGING_QUEUE_TYPE:classic}` |

### 21.3 Measured results on kind

| Test | Result |
|---|---|
| Idle footprint | Spring services 358–395 MiB, gateway 281, notification 276; Redis HA 3 × (≈ 11 + 5 MiB), ≈ 60 m CPU in total; RabbitMQ cluster 135–214 MiB per member, ≈ 220 m CPU in total; whole node 5.6 GiB with the full HA stack |
| **Redis primary hung** (`CLIENT PAUSE 25000 ALL`) while a client calls `/api/users/me` every second | Sentinel promoted `redis-2`; the old primary rejoined as replica; **4 requests rejected (fail-closed) during ~25 s**, then normal; the revoked token **stayed revoked**; new logins OK |
| Redis primary pod deleted | Pod back as primary in ~30 s (restart faster than the 5 s down-after + election); 5 rejected requests |
| **RabbitMQ follower member killed** | 20/20 persistent messages accepted during the outage; the restarted member serves all 21; 3 members back; 10/10 services ready |
| **RabbitMQ quorum leader killed** | **new leader in 3 s**, no message lost, 7 application connections re-established |
| Revocation backup → Redis emptied → restore | revoked token valid again after the loss (the problem), **rejected again after restore**, identical absolute expiries; expired entries skipped; second restore = no-op; works against the current Sentinel primary |
| `restore.sh` end to end | 1 DLQ message + 3 revocations lost → both restored, row counts verified, 8 services ready |
| `verify-backup.sh` | rejects a tampered dump (checksum), a truncated Mongo archive (test restore) and a truncated Postgres dump (full read) |
| `cleanup.sh QUIESCE_ONLY=1` | 9 job locks held, outbox and queues drained, verified backup, service fully restored |
| `cleanup.sh` abort paths | unconsumed message (drain timeout) → abort; failing S3 upload → abort; both: **nothing deleted, service restored**, locks released, freeze removed |
| SQL helpers in RDS mode (`PG_POD=none`) | outbox count and job freeze/unfreeze through a throwaway `psql` pod |
| **Full session loop** — `cleanup.sh` with phase C → `kubectl apply -k local-full` on an empty namespace → `restore.sh` | namespace and its 4 volumes deleted only after a verified backup; fresh stack up; restore verified (row counts, 3 revocations, DLQ); login OK |
| **Clean in-place migration** local-full → local-ha (`rabbitmq-queue-migration.sh`) | drained, 29 classic queues deleted, StatefulSets re-created, **29/29 quorum queues on 3 members**, revocations kept, all 18 pods ready in ~5 min; login OK |
| Jenkinsfile | `Jenkinsfile successfully validated` (declarative linter of a throwaway `aulara-jenkins:local`) |

### 21.4 Problems found by the validation (and fixed)

1. **Relaxed binding:** `AULARA_MESSAGING_QUEUE_TYPE` binds to `aulara.messaging.queue.type`, not
   `queue-type` — the switch silently stayed off. Fixed with an explicit mapping in the shared config.
2. **`Declarables` beans:** notification-service declares its queues as one collection bean; the first version of
   the processor missed them and they stayed classic (→ `PRECONDITION_FAILED` for every other service). Fixed
   and covered by a test.
3. **Stale fat jars:** Maven did not repackage modules whose own sources were unchanged, so 5 images still
   contained the old shared library. Images must be built from `./mvnw clean package` (the Jenkins pipeline
   builds from a clean workspace).
4. **Migration script:** a surviving application pod re-declared classic queues right after they were deleted,
   and the RabbitMQ member check ran before the members had joined. Fixed: the script now requires zero
   application pods before deleting queues and waits up to 3 min for 3 running members.
5. **Unexplained empty export:** once, during the first (broken) migration attempt, the revocation export
   returned 0 keys while the keys existed; not reproduced in later runs. Safeguard added: every export is
   cross-checked with an independent `SCAN` count and rejected if it is short.
6. Native Windows `curl` cannot write to `/dev/null` with MSYS path conversion disabled — scripts use shell
   redirection instead.

### 21.5 Capacity decision

Both HA datastores fit in DEMO (3 × t3.large) at steady state (requests ≈ 70 % of allocatable CPU, ≈ 42 % of
memory; real use far lower). After a node loss, requests reach **93 %** of the survivors' CPU with both clusters
and **88 %** with Redis HA only. Therefore **Redis Sentinel is enabled in DEMO; the RabbitMQ cluster is optional**
— enabled in the rehearsal, kept for the defence only if the node-loss test reschedules every pod. DEV keeps the
single Redis and single broker (no cost or capacity change). Hourly cost is unchanged (same nodes); the extra
4 × 1 GiB gp3 volumes cost < $0.01 per session.

### 21.6 Still to validate on AWS

- Sentinel and quorum cluster across **two AZs** (zonal EBS, pod anti-affinity on real nodes, node-loss test).
- ALB IP targets + readiness gates with the longer `preStop`.
- `cleanup.sh` phase C (ALB deletion wait, EBS release, `terraform destroy`, `AWS_VERIFY`), S3 upload/compare.
- `rds-lifecycle.sh` against the real instance: stop/start, 7-day auto-start tag, snapshot + restore with the
  same identifier, endpoint file, Multi-AZ conversion and forced failover **in a rehearsal session**.
- `pg_sql` throwaway pod with `sslmode=require` against RDS; whether the RDS master can create a `BYPASSRLS` role.
- Jenkins deploy freeze against EKS; Lettuce reconnect time with a real network partition (consider
  `spring.data.redis.timeout` ≈ 2 s to shorten the fail-closed window).

---

## 22. Revision 4 — Terraform, EKS overlays and HTTPS with Namecheap DNS

### 22.1 What exists now (written and validated locally; nothing applied)

| Item | Location |
|---|---|
| Terraform roots | `terraform/bootstrap`, `foundation`, `database`, `session` (S3 remote state, `use_lockfile = true`, AWS provider 6.72.0, Terraform ≥ 1.11) |
| Environment files | `terraform/environments/foundation.tfvars` (domain), `dev.tfvars`, `demo.tfvars` (feature flags) |
| EKS overlays | `deploy/k8s/overlays/eks-dev`, `eks-demo` (+ `redis-auth`) built from `components/eks` and `components/eks-demo-ha` |
| RDS init | `deploy/k8s/eks/db-init-job.yaml` (role `aulara_app` + 6 databases, idempotent, no hard-coded password) |
| Scripts | `install-cluster-addons.sh` (ALB controller, kube-prometheus-stack, optional Cluster Autoscaler), `deploy-eks.sh`, `show-endpoint.sh` |
| Procedure | `terraform/README.md` |

### 22.2 HTTPS design (Namecheap DNS, no Route 53)

```text
Namecheap DNS (manual)                         AWS
  _xxxx.app  CNAME  _yyyy.acm-validations.aws  ──► ACM certificate app.<domain>   (foundation, persistent, free)
  app        CNAME  aulara-alb-….elb.amazonaws.com ──► ALB (session, from the Ingress)
                                                     ├─ :80   → 301 → https://
                                                     └─ :443  TLS 1.2/1.3 (ELBSecurityPolicy-TLS13-1-2-2021-06)
                                                           ├─ /api → api-gateway pods
                                                           └─ /    → frontend pods
```

- **Certificate**: `aws_acm_certificate` (DNS validation) in the foundation layer, for `<app_subdomain>.<domain_name>`
  (+ optional `extra_certificate_names`). Terraform prints the validation records already in Namecheap's format
  (`namecheap_host` without the domain and without trailing dot). `wait_for_certificate_validation = true` on a
  second apply waits until ACM reports `ISSUED`. Keeping the validation CNAMEs lets ACM renew automatically.
- **ALB**: created by the AWS Load Balancer Controller from `components/eks/ingress.yaml` (`listen-ports`
  80 + 443, `ssl-redirect: 443`, `certificate-arn` from the foundation output, IP targets, readiness gates).
  It lives only during the session and is deleted by `cleanup.sh` before `terraform destroy`.
- **Endpoint after each deployment**: `deploy-eks.sh` (and the Jenkins Deploy stage) prints the ALB DNS name and
  the exact Namecheap CNAME to set (`Host: app`, TTL 1 min). `show-endpoint.sh` re-prints it and says whether
  public DNS already points to the new ALB.
- **Variables**: `domain_name`, `app_subdomain` (default `app`; the apex cannot be a CNAME), `enable_https`,
  `extra_certificate_names`, `wait_for_certificate_validation`. `deploy-eks.sh HTTPS=0` serves HTTP only (e.g.
  while the certificate is still pending).
- **Application side**: `CORS_ALLOWED_ORIGINS=https://<app domain>`, `TRUSTED_PROXY_COUNT=1` (client IP behind the
  ALB for the rate limits), frontend Service `ClusterIP`.

**Trade-off of a session-scoped ALB:** its DNS name changes every session, so the `app` CNAME is edited at
Namecheap each time (1 minute; TTL 1 min). The alternative, a permanent ALB, costs ~$16–22 per month idle —
more than the whole idle budget — so it is not used.

### 22.3 Local validation

| Check | Result |
|---|---|
| `terraform fmt -recursive` (1.17.1) | formatted (one alignment fix) |
| `terraform init -backend=false` + `validate` on bootstrap / foundation / database / session | **4 × valid** — found and fixed one real error (template interpolation in a comment of the Jenkins user-data) |
| Jenkins user-data rendered with `templatefile()` | rendered, `bash -n` OK |
| `kubectl kustomize` of eks-dev / eks-demo / eks-demo-mq | 31 / 36 / 39 objects (+ the db-init Job); PostgreSQL removed, frontend ClusterIP, gp3 default, preStop 20 s on all 9 Deployments, DEMO 2 replicas + HPA min 2 + PDBs, **no local secret** in the output |
| `deploy-eks.sh RENDER_ONLY=1` (stub Terraform outputs) | every placeholder filled; HTTPS=1 → listeners 80+443, cert, redirect, `https://` CORS; HTTPS=0 → listener 80 only; temporary secrets file removed |
| `kubectl apply --dry-run=server` on kind (empty namespace) | dev 32/32, demo 37/37, dev-HTTP 32/32 objects accepted |
| `db-init` Job against PostgreSQL 17 with a **non-superuser** master (as on RDS), run twice | found and fixed two RDS-only failures (`ALTER ROLE … NOSUPERUSER` refused; PostgreSQL 16+ needs `GRANT aulara_app TO CURRENT_USER WITH SET`); then idempotent, role `NOSUPERUSER NOBYPASSRLS`, 6 databases, schemas owned by `aulara_app`, password rotation works |
| `show-endpoint.sh` with a fake Ingress status | prints the ALB name and the Namecheap CNAME; reports the current DNS target |
| Jenkinsfile | `successfully validated` |

### 22.4 To verify in the first lab session
ACM certificate creation and issuance after the Namecheap CNAMEs; ALB controller with `LabRole` via IMDS;
`aws_eks_access_entry` for `LabRole` (remove it from `additional_admin_role_names` if the cluster is created *as*
`LabRole`); the `metrics-server` and `amazon-cloudwatch-observability` managed add-ons on 1.37; Lambda creation
with `LabRole`; NAT Gateway permission (else `network_mode = "public-nodes"`).

---

## 23. Revision 5 — Jenkins is the only CI/CD path (DEV and DEMO)

### 23.1 Design
| Concern | Decision |
|---|---|
| Where | `enable_jenkins = true` in `dev.tfvars` and `demo.tfvars` (and the variable default); session-scoped: created by every `terraform apply`, destroyed by every `destroy` |
| No manual push | No local image-push workflow exists: the nine images reach ECR only through the Jenkinsfile |
| Configuration that survives a destroyed controller | `jenkins/casc/aulara.yaml` (configuration as code) rebuilds the admin user, the GitHub credential, the global variables (`AULARA_ENV`, `ECR_REGISTRY`, `STATE_BUCKET`, `JAVA_HOME` = JDK 25) and the `aulara` job at every boot. Secrets stay in **SSM Parameter Store** (SecureString, free standard tier, kept between sessions): `/aulara/jenkins/admin-password` (generated at the first boot), `/aulara/jenkins/github-token` (created once by the operator; the repository is private), `/aulara/<env>/AULARA_*` (application secrets). Never in git, user data or Terraform state |
| Tags and reuse | Tag = git commit (12 chars). *Resolve images* runs `ecr describe-images` for the nine repositories; only missing images are built and pushed. All present (typical new session on the same commit) → build, test, scan and push stages are skipped. `FORCE_REBUILD` overrides. Tests always gate a push: an image exists in ECR only if its commit passed the pipeline |
| Empty ECR | First session: nothing found → full test/scan/build/push of the nine images, then deployment |
| Empty cluster | Every session starts with one. The Deploy stage waits for the cluster (`aws eks wait cluster-active`) and the AWS Load Balancer Controller, then runs `deploy-eks.sh` with Terraform outputs read from the **S3 state objects** (no Terraform on the agent) and secrets from SSM: RDS init Job, overlay, rollouts, ALB name. Running app → image rolling update, one deployment at a time; `FULL_DEPLOY` re-applies the overlay |
| Self-start | The first SCM poll of the freshly created job finds no previous build and starts one, so a session deploys itself once `install-cluster-addons.sh` has run |
| HTTPS | `HTTPS=auto`: the 443 listener is added only if ACM reports the certificate `ISSUED` (an ALB cannot use a pending one); after issuance, one `FULL_DEPLOY` build (or the next session) adds it |

### 23.2 Cost
Jenkins (t3.medium + 40 GB gp3) now runs 4 h in DEV too (+$0.09 vs rev. 4) and its downloads go through the NAT
(+~3 GB, +$0.13). DEV ≈ **$2.10** / 4 h (target $2.50), DEMO ≈ **$3.13** / 4 h (target $5); budget plan ≈ $42 of $50
(§16). Reusing images saves ≈ 20 min of t3.medium + NAT traffic in every session that does not change code.

### 23.3 Local validation (no AWS call)
| Check | Result |
|---|---|
| `terraform fmt` + `validate` (session, database) | valid |
| Jenkins user data rendered with `templatefile()` | `bash -n` OK, 7 KB (limit 16 KB), JCasC `${…}` placeholders preserved for Jenkins |
| Throwaway controller with the same plugins + `casc/aulara.yaml` + file secrets | anonymous → 403, wrong password → 401, admin → 200; job `aulara` with `H/2` polling, private-repo URL, credential `github`, `Jenkinsfile`, lightweight checkout; credential = token file; global variables set; **first poll started build #1** (clone refused with the dummy token, as expected) |
| Jenkinsfile on that controller, stub `aws`/`kubectl` | declarative linter OK; ECR empty → nine images to build, Maven stage reached; ECR full → *reusing them*, every build stage skipped, nine one-at-a-time `set image` + rollouts, ALB name printed; empty cluster → `deploy-eks.sh dev` with `TF_STATE_BUCKET`, `SECRETS_SSM_PATH=/aulara/dev`, `HTTPS=auto` |
| `deploy-eks.sh RENDER_ONLY=1` with stub S3 state / SSM / ACM | outputs from the state JSON; SSM value with `'` and `$` round-trips exactly; a parameter name outside `AULARA_*` ignored (no injection); certificate pending → HTTP only, forced `HTTPS=1` → 443 + certificate; missing secret → clear failure |

### 23.4 To verify in the lab
`LabRole` permissions for `ssm:GetParameter(s)ByPath`/`PutParameter` (else create the admin password parameter by
hand), `s3:GetObject` on the state bucket and ECR push from the instance profile; build time of the full pipeline
on t3.medium (use t3.large if > 25 min); Testcontainers inside the Jenkins container through the host Docker socket.

---

## 24. First lab run — S3 buckets cannot be managed by Terraform

**Observed** (first `terraform apply` of `bootstrap` in the lab): the bucket `aulara-tfstate-<account>` was
created, then the apply failed with *AccessDenied … s3:GetBucketObjectLockConfiguration … explicit deny in a
service control policy*. The AWS provider's `aws_s3_bucket` resource always reads the Object Lock configuration
after creating (and on every refresh of) a bucket, and the AWS Academy SCP denies that action — so no S3 bucket
can be managed by Terraform in the lab. The same would have failed for the backups bucket in `foundation`.

**Change:** the Terraform `bootstrap` root is removed. `scripts/aws/bootstrap-buckets.sh` creates — or, when
they exist, re-configures — the state and backups buckets with the AWS CLI (public access block, versioning,
SSE-S3, TLS-only policy, lifecycle, tags); a setting refused by the lab is a warning, not a failure.
`foundation` no longer creates the backups bucket: it computes its name (`local.backups_bucket`) for the Lambda
and the `backups_bucket` output. The Terraform S3 *backend* is unaffected (object reads/writes only).

**Validated locally:** `terraform fmt` + `validate` (foundation); the script against a stub AWS CLI — existing
state bucket kept and re-configured, missing buckets created, a refused setting reported as `WARN` with exit 0,
the 6 JSON documents (policies, encryption, lifecycle) valid.

**In the lab, after `git pull`:** remove the failed run's local files
(`rm -rf terraform/bootstrap`), run `./scripts/aws/bootstrap-buckets.sh`, continue with `foundation`.

