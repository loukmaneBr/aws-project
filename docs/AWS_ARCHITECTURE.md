# Aulara on AWS — Architecture and component guide

> Planned AWS deployment of Aulara (EKS, AWS Academy Learner Lab, `us-east-1`).
> Everything here is **designed and locally validated on Kubernetes (kind)**; AWS resources are created
> only when Terraform is applied in a lab session. Items marked ⚠️ are verified in the first lab session.
>
> Lab checks already confirmed: identity `voclabs` (account `637423465079`), `LabRole` and
> `LabInstanceProfile` exist, EKS **1.37** in standard support, `aws-ebs-csi-driver v1.68.1-eksbuild.1`
> available for 1.37, `t3.small/medium/large` launchable, ECR / S3 / DynamoDB / CloudWatch accessible.

---

## 1. Two tiers, one codebase

A single Terraform variable selects the tier: `tier = "dev"` or `tier = "demo"`.

| | Dev / training | Final presentation (demo) |
|---|---|---|
| Worker nodes | 2× t3.large (one per AZ) | 3× t3.large across 2 AZs |
| frontend + api-gateway | 1 replica each | 2 replicas, one per AZ, with PodDisruptionBudgets |
| PostgreSQL (RDS) | Single-AZ | Multi-AZ (synchronous standby in the second AZ) |
| Jenkins | Started only when testing CI | Runs live |
| CloudWatch | Basic metrics and logs | Container Insights |
| CloudWatch → SNS → Lambda | Off | On (incidents to DynamoDB + S3) |
| HTTPS with own domain | Off | Optional |
| **Estimated cost / 4-hour session** | **~$2.00–2.50** | **~$3.00–3.50** |

Common to both tiers: `LabRole` everywhere (no AWS keys anywhere), no NAT gateway, only the load balancer is
public. ECR, S3, DynamoDB and RDS storage are kept between sessions; the cluster, nodes and load balancer are
destroyed after every session.

**Budget plan (out of $50):** ~8 dev sessions ($20) + 2 demo sessions (~$7) + RDS storage (~$5) ≈ $32,
leaving ~$18 margin. If the credit runs out the lab shuts down — never let that happen before the defense.

---

## 2. Creation order

```
ONCE (start of project)        EVERY SESSION                            END OF SESSION
1. Foundation (Terraform)  →   2. Network + EKS (Terraform, ~20 min) →   backup.sh -> S3
   S3 state · ECR ·            3. EKS add-ons                            cleanup.sh
   DynamoDB · RDS              4. App + datastores (kubectl apply -k)    terraform destroy
                               5. Monitoring + alerting                  RDS -> stopped
                               6. Restore or seed data
```

There are **two separate Terraform roots**:

- **foundation** — created once, kept (cents per month): state bucket, ECR, backups bucket, DynamoDB, RDS.
- **session** — created at the start of each lab session, destroyed at the end: network, EKS, Jenkins,
  alerting.

The split guarantees that a session `terraform destroy` can never delete images, backups or the database.

---

## 3. Foundation — created once, kept between sessions

### S3 state bucket + DynamoDB lock table (`aulara-tfstate-…`, `aulara-tflock`)
- **Created by:** a bootstrap step of the foundation Terraform, the very first time.
- **How it works:** Terraform stores what it has built in this bucket instead of on a laptop, so session 2
  knows what session 1 created — even when run from CloudShell. The lock table prevents two `apply` runs
  from colliding.

### ECR repositories (9)
`aulara-api-gateway`, `aulara-organization-service`, `aulara-user-service`, `aulara-course-service`,
`aulara-session-service`, `aulara-subscription-service`, `aulara-payment-service`,
`aulara-notification-service`, `aulara-frontend`.
- **Created by:** foundation Terraform.
- **How it works:** Jenkins pushes each built image here, tagged with the build number. EKS nodes pull from
  ECR using `LabRole` — no registry passwords. Images survive between sessions, so nothing is rebuilt
  unless the code changed.

### S3 backups bucket (`aulara-backups-…`)
- **Created by:** foundation Terraform.
- **How it works:** `scripts/aws/backup.sh` uploads the MongoDB export at the end of each session; the
  Lambda remediation flow (section 9) stores its JSON incident reports here.

### DynamoDB tables (`aulara-audit`, `aulara-incidents`)
- **Created by:** foundation Terraform, `PAY_PER_REQUEST` billing (≈ $0 at this volume).
- **How it works:**
  - `aulara-audit` — organization-service mirrors every audit entry here **after** the Postgres transaction
    commits (P6 feature; on AWS without an endpoint override, credentials come from the node role).
    Keys: `pk = ORG#<id>`, `sk = <instant>#<uuid>`.
  - `aulara-incidents` — written by the remediation Lambda.

### RDS PostgreSQL (`aulara-db`, PostgreSQL 17)
- **Created by:** foundation Terraform, in database subnets, with a security group that only accepts port
  5432 from the EKS nodes. Dev: Single-AZ. Demo: **Multi-AZ** (synchronous standby in the other AZ).
- **How it works:**
  - Hosts the **6 service databases**: `organization_db`, `user_db`, `course_db`, `session_db`,
    `subscription_db`, `payment_db`.
  - First deployment: a one-off Kubernetes **Job** runs the same `postgres-init.sql` used locally (creates
    the 6 databases and the non-superuser `aulara_app` role) with the RDS master credentials.
  - Services connect as `aulara_app` (not a superuser), so PostgreSQL **Row-Level Security** keeps isolating
    tenants.
  - Automatic daily backups and point-in-time recovery are provided by RDS.
  - Between sessions RDS is **stopped** (storage cost only). ⚠️ AWS auto-restarts a stopped instance after
    7 days; `cleanup.sh` checks for this and stops it again.

---

## 4. Network — created every session

### VPC `10.0.0.0/16`, 2 public subnets (`us-east-1a`, `us-east-1b`), Internet Gateway, route table
- **Created by:** session Terraform.
- **How it works:** the private network everything lives in. Public subnets with an Internet Gateway let the
  nodes reach ECR and AWS APIs **without a NAT gateway** (saves ~$35/month). Two AZs mean losing one data
  centre does not take the application down.

### Security groups
- **Created by:** session Terraform.
- **How it works:**
  - Load balancer — accepts 80 (and 443 if HTTPS) from the internet.
  - Nodes — accept traffic only from the load balancer and from each other.
  - RDS — accepts 5432 only from the nodes.
  - Jenkins — 8080 open **only to the operator's own IP address**.

  Nothing else is reachable from outside (Deliverable #6).

---

## 5. EKS cluster

### EKS control plane — Kubernetes 1.37
- **Created by:** session Terraform with `LabRole` as the cluster role (IAM role creation is not allowed in
  the lab and not needed). ~12–15 minutes.
- **How it works:** AWS runs the Kubernetes control plane (API server, scheduler, etcd). It is managed with
  `kubectl` from CloudShell or Jenkins after `aws eks update-kubeconfig`.

### Managed node group — dev: 2× t3.large · demo: 3× t3.large
- **Created by:** session Terraform with `LabRole` as the node role, spread across both AZs.
- **How it works:** the EC2 instances that run the pods. If one fails, AWS replaces it and Kubernetes
  reschedules its pods onto the others.

### EKS add-ons (installed by Terraform)
| Add-on | Purpose |
|---|---|
| `vpc-cni` | Gives every pod a real IP address in the VPC |
| `coredns` | Cluster DNS — resolves `http://user-service:8081`, which is why Eureka is not needed |
| `kube-proxy` | Load-balances traffic for each Service across its pods |
| `aws-ebs-csi-driver` (`v1.68.1-eksbuild.1`) | Creates a **gp3 EBS volume** automatically for every PersistentVolumeClaim (MongoDB, Redis, RabbitMQ, Prometheus, Grafana) |
| `metrics-server` | Pod CPU/memory metrics read by the HorizontalPodAutoscaler (falls back to the official manifest if the add-on is unavailable) |

---

## 6. Ingress — getting traffic in

### Network Load Balancer
- **Created by:** **Kubernetes, not Terraform.** Applying the `frontend` Service of type `LoadBalancer`
  (with the NLB annotation in the EKS overlay) makes EKS request an NLB from AWS.
- **How it works:**
  - Gets a public DNS name such as `a1b2….elb.us-east-1.amazonaws.com` — the application URL.
  - Spreads traffic across the frontend pods in both AZs.
  - The gateway's `CORS_ALLOWED_ORIGINS` is set to this DNS name (browsers send `Origin` on every write —
    finding from local validation).
  - It is deleted together with the namespace, which is why `cleanup.sh` deletes namespaces **before**
    `terraform destroy`.

### Optional (demo): ACM certificate + Route 53
- ⚠️ Only if allowed in the lab: `https://app.aulara.study` with a free ACM certificate.

---

## 7. Aulara application pods

All created by `kubectl apply -k deploy/k8s/overlays/eks` — the same base manifests validated locally,
plus EKS-specific settings: ECR image references, gp3 storage, the NLB DNS name in the CORS allow-list,
`prod,k8s` profiles (no `dev`), and real Secrets.

Every backend service:
- loads its configuration from the `config-repo` ConfigMap (replaces Config Server);
- finds the other services through Kubernetes DNS (`application-k8s.yml` maps each service id to its
  Service address — replaces Eureka for `@LoadBalanced` clients);
- exposes `/actuator/prometheus`, liveness and readiness probes;
- shuts down gracefully, with a `preStop` delay so rolling updates never drop requests.

| Component | What it does | Talks to |
|---|---|---|
| **frontend** | nginx serves the React SPA; `/api/*` is proxied to the gateway | api-gateway |
| **api-gateway** | Single entry point: JWT validation, rate limiting, CORS, routing (`/api/users/**` → user-service, …). **Autoscales 1→5** (HPA, CPU 70%) | Redis (token blacklist, rate limits), all services |
| **organization-service** | Schools (tenants), branches, sign-up, Super-Admin console, plans/invoices, public directory, school media. Announces new schools to every other service | RDS `organization_db`, RabbitMQ, DynamoDB `aulara-audit` |
| **user-service** | Login, JWT + rotating refresh tokens, users and roles, parent ↔ student links | RDS `user_db`, Redis, RabbitMQ |
| **course-service** | Courses, groups, enrolments; validates teachers with user-service | RDS `course_db`, RabbitMQ |
| **session-service** | Timetable, rooms, holidays, attendance, change requests; prevents double-booking | RDS `session_db`, RabbitMQ |
| **subscription-service** | Session packs and monthly plans; counts sessions used, expires plans | RDS `subscription_db`, RabbitMQ |
| **payment-service** | Payment ledger, charges, receipts, finance summaries | RDS `payment_db`, RabbitMQ |
| **notification-service** | Turns events into in-app notifications and emails (Resend), in FR/EN/AR | MongoDB, RabbitMQ |

Start-up safeguard: organization-service has an **initContainer** that waits (max 5 minutes) until every
consumer's registry queue exists in RabbitMQ before it announces the default school — otherwise the event is
dropped on a fresh cluster and slug login fails. Every Learner Lab session starts a fresh cluster, so this
matters on each session.

**Demo tier only:** frontend and api-gateway run 2 replicas spread across AZs, with PodDisruptionBudgets so
at least one copy stays up during updates or a node failure.

---

## 8. Datastores inside the cluster

### MongoDB · Redis · RabbitMQ (StatefulSets)
- **Created by:** the same `kubectl apply`. Each requests a volume; the EBS CSI driver creates a **gp3** disk.
- **How it works:**
  - **MongoDB** — stores notifications. Saved by `backup.sh` → S3 at session end, restored next session.
  - **Redis** — token blacklist, login lockout, rate-limit counters (temporary by nature).
  - **RabbitMQ** — event bus between services (transactional outbox on the publisher side, idempotent
    inbox on the consumer side). Uses a named user, not `guest`.

**Why not managed versions?** Amazon MQ takes ~20 minutes to create each session and cannot be paused;
DocumentDB has an expensive minimum size; ElastiCache adds ~10 minutes and brings little here.

---

## 9. Monitoring (Deliverable #4)

### Prometheus + Grafana
- **Created by:** **kube-prometheus-stack** installed with Helm from **CloudShell** (Linux — the Helm block
  only applied to the Windows workstation).
- **How it works:**
  - Prometheus scrapes every service's `/actuator/prometheus` through the **ServiceMonitor**
    (`deploy/k8s/monitoring/servicemonitor.yaml`) and loads the alert rules from the **PrometheusRule**
    (`deploy/k8s/monitoring/prometheusrule.yaml`).
  - Both store their data on **gp3 persistent volumes**.
  - Grafana imports the "Aulara — Overview" dashboard (p95 latency, 5xx rate, outbox age, DB pool, jobs).

### CloudWatch Container Insights (demo tier)
- **Created by:** the `amazon-cloudwatch-observability` EKS add-on.
- **How it works:** ships node and pod CPU/memory/logs to CloudWatch — the basis of the
  **Prometheus vs CloudWatch comparison** required by the deliverable.
- ⚠️ Requires CloudWatch agent permissions on `LabRole`; verified in the first session, with basic
  CloudWatch metrics as the fallback.

---

## 10. Automated remediation (Deliverable #5)

- **Created by:** session Terraform (the Python Lambda code is zipped automatically).
- **How it works:**
  1. A **CloudWatch alarm** watches EKS node CPU.
  2. Above **75%** for a few minutes it fires and publishes to the **SNS topic** `aulara-alerts`.
  3. SNS invokes the **Lambda** `aulara-remediation` (execution role: `LabRole`).
  4. The Lambda writes an incident record (time, metric, value, node) to **DynamoDB `aulara-incidents`**
     and a **JSON report to the S3 backups bucket**.
- **Demo:** run a k6 load test → the alarm fires → the incident appears in DynamoDB.
- The lab's own resources (`MainMonitoringFunction`, `ModLabRole`, `RoleCreationFunction`,
  `RedshiftOverwatch`, `RedshiftEventSubscription`, `RedshiftSNS`) belong to AWS Academy and are **never
  touched**. Everything created for Aulara is prefixed `aulara-`.

---

## 11. Jenkins CI/CD (Deliverable #2)

### Jenkins server (EC2 t3.small)
- **Created by:** session Terraform with `LabInstanceProfile` (attaches `LabRole` — **no AWS keys stored
  anywhere**). User-data installs Docker, JDK 25, Maven, Node 22, Trivy, gitleaks, aws-cli, kubectl and
  Jenkins with the Pipeline plugins.
- **How it works:** a GitHub **webhook** triggers the existing root `Jenkinsfile`:
  1. build and test (`mvn verify`, including the tenant-isolation and failure-mode packs) + frontend build;
  2. security scans — Trivy (dependencies) and gitleaks (secrets), in parallel;
  3. build the 9 images, scan them with Trivy, **push to ECR**;
  4. `kubectl set image` + `rollout status`;
  5. **rollback** stage (`ROLLBACK_TAG`).
- Dev tier: started only when testing the pipeline. Demo tier: runs live.

---

## 12. Secrets and session lifecycle

### Kubernetes Secrets
JWT key, `aulara_app` password, RabbitMQ password, platform-admin credentials, Resend API key.
- **Created by:** a deploy script from values kept **outside git** (generated per session or stored in SSM
  Parameter Store — ⚠️ availability verified in the first session).
- **How it works:** pods read them as environment variables. Nothing secret is committed.

### End of session — `CLEANUP_CONFIRM=yes ./scripts/aws/cleanup.sh`
1. MongoDB backup → S3.
2. Delete the `aulara` and `monitoring` namespaces (removes the NLB and the EBS volumes).
3. `terraform destroy` on the **session** root (cluster, nodes, Jenkins, network, alerting).
4. Stop RDS.
5. Verify nothing billable remains.

Kept: ECR, S3, DynamoDB, stopped RDS (cents per month).

### Start of next session
1. `terraform apply` on the session root (~20 minutes).
2. `kubectl apply -k deploy/k8s/overlays/eks`.
3. Restore MongoDB from S3 — PostgreSQL is already there (RDS).

---

## 13. Not deployed on AWS — by design

| Component | Replaced on Kubernetes by |
|---|---|
| **config-server** (Spring Cloud Config) | The `config-repo` ConfigMap + Secrets |
| **discovery-server** (Eureka) | Kubernetes DNS + `application-k8s.yml` (SimpleDiscoveryClient instances) |
| **DynamoDB Local** | Real Amazon DynamoDB |

All three remain in the project: `docker compose up` still runs Aulara exactly as before.

---

## 14. Mapping to the seven Expected Deliverables

| # | Deliverable | Where it lives |
|---|---|---|
| 1 | Infrastructure as Code | Terraform: foundation + session roots (sections 3–5, 10, 11) |
| 2 | Jenkins CI/CD | Jenkins EC2 + root `Jenkinsfile` (section 11) |
| 3 | Kubernetes orchestration | EKS, probes, rolling update/rollback, HPA, PDBs (sections 5–7) |
| 4 | Observability & alerts | Prometheus + Grafana on gp3, PrometheusRule, Container Insights (section 9) |
| 5 | Managed & serverless | RDS, DynamoDB, CloudWatch → SNS → Lambda → DynamoDB + S3 (sections 3, 10) |
| 6 | Security & FinOps | LabRole only, security groups, Secrets outside git, two tiers, cleanup (sections 1, 4, 12) |
| 7 | Documentation & defense | This document, `docs/LOCAL_VALIDATION.md`, `docs/DEPLOYMENT_ROADMAP.md` |
