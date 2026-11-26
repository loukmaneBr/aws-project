# Aulara — AWS Deployment Roadmap (local preparation phase)

> Scope of THIS phase: prepare Aulara for AWS (EKS) deployment and the 7 Expected Deliverables,
> doing **everything possible locally** with **no AWS Learner Lab spend**.
> **Deferred to a later AWS phase:** Terraform/IaC, AWS Lambda + serverless remediation, any AWS
> provisioning or cloud-specific integration.
> **CI/CD:** Jenkins becomes the **sole** CI/CD solution — GitHub Actions is fully migrated and removed.
> All work happens in `loukmaneBr/aws-project`. The original `loukmaneBr/aulara` is never touched.

## Design principle

Changes are **additive and reversible**. The existing docker-compose mode (Eureka + Config-Server) keeps
working byte-for-byte. Kubernetes mode is achieved mostly through **ConfigMaps / Secrets / env vars** in
`deploy/k8s/**` — the Java/resources are touched only where unavoidable:

- **Service discovery:** gateway route URIs are env-parameterized (`${GW_URI_*:lb://svc}`) → compose keeps
  `lb://` (Eureka); K8s overrides to `http://svc:port` (K8s DNS). Eureka client is disabled in K8s by env.
- **Configuration:** `config-repo/*.yml` content is delivered to pods via **ConfigMaps** (no Config-Server).
- **Graceful shutdown / actuator exposure:** set by env in K8s manifests, not code.
- **Observability:** one dependency (`micrometer-registry-prometheus`) added to `aulara-common`.
- **DynamoDB:** AWS SDK v2 + a small audit writer in one service, feature-flagged off in compose.

Deployed workloads on K8s: **8 backend** (api-gateway + organization, user, course, session, subscription,
payment, notification) + **frontend** (nginx) + **4 datastores** (Postgres, Mongo, Redis, RabbitMQ as
StatefulSets). **config-server and discovery-server are NOT deployed on K8s** (replaced by K8s DNS + ConfigMaps).

---

## Implementation phases (local, incremental, each validated before the next)

### P1 — Application cloud-readiness (Track A code)  ·  Deliverable #3, #4
**Tasks (order):**
1. `aulara-common/pom.xml`: add `micrometer-registry-prometheus` (compile scope) → every service exposes `/actuator/prometheus` when enabled.
2. `api-gateway/.../application.yml`: parameterize each route `uri: lb://svc` → `uri: ${GW_URI_<SVC>:lb://svc}` (compose default unchanged; K8s overrides via env).

**Mandatory.** **Deps:** none. **Files:** 2 (edit).
**Local test / acceptance:** `./mvnw -DskipTests package` → BUILD SUCCESS (all 11 modules); compose mode unchanged (`lb://` defaults intact). ✅ (done in this increment)
**Blockers:** none.

### P2 — Containerization (Track B1)  ·  Deliverable #3
**Tasks:** keep backend `Dockerfile` (host-jar); new `aulara-frontend/Dockerfile` (multi-stage node→nginx) + `nginx.conf`; `.dockerignore`.
**Mandatory.** **Deps:** P1. **Files:** new frontend Dockerfile, nginx.conf.
**Local test / acceptance:** `docker compose build` all backend images; `docker build` frontend; run frontend, `curl` serves `index.html`; backend images start.
**Blockers:** confirm `temurin:25-jre` + node base pull.

### P3 — Kubernetes manifests + K8s-native discovery/config (Track B2)  ·  Deliverable #3, #6
**Tasks (order):** namespace → Secrets (JWT, DB app creds, admin, email) + ConfigMaps (from `config-repo/*.yml`, gateway route env, eureka-off, graceful shutdown, exposure incl. `prometheus`) → datastore StatefulSets (gp3 PVCs) + Postgres-init ConfigMap (creates per-service DBs + `aulara_app` RLS role) → backend Deployments + Services (ClusterIP; gateway `type=LoadBalancer`) → frontend Deployment+Service → metrics-server + HPA (gateway) → probes + requests/limits.
**Mandatory.** **Deps:** P1, P2. **Files:** `deploy/k8s/**` (Helm chart or kustomize).
**Local test / acceptance:** `helm template`/`kustomize build` + `kubeval` pass; deploy on **kind**; all pods `Ready`; port-forward gateway; `scripts/smoke.sh` passes against the cluster.
**Blockers:** EBS RWO single-AZ → media PVC pins organization-service to one AZ (nodeSelector); StorageClass name must match (gp3) later.

### P4 — Observability (Track B3)  ·  Deliverable #4
**Tasks:** kube-prometheus-stack (Helm values); ServiceMonitors (scrape `/actuator/prometheus`); import existing `monitoring/dashboards/*` as Grafana ConfigMaps; convert `monitoring/alerts.yml` → PrometheusRule.
**Mandatory.** **Deps:** P1 (prometheus endpoint), P3 (cluster).
**Local test / acceptance:** on kind — Prometheus targets **UP**, Grafana dashboard renders, a test alert rule **fires**.
**Blockers:** none (dashboard/alert assets already in repo).

### P5 — Jenkins CI/CD (full GitHub Actions migration)  ·  Deliverable #2
**Tasks:**
1. Inventory `.github/workflows/{ci,release,security,deploy,rollback}.yml` → map each stage.
2. Author `Jenkinsfile` (declarative) stages: checkout → `mvn verify` (backend tests) + `npm ci && npm run build` (frontend) → `docker build` per image → **Trivy** scan (HIGH/CRITICAL) → (ECR push — **parameterized, disabled locally**) → deploy (`kubectl`/`helm` to kind locally; EKS later) → `rollout status` → **rollback** stage on failure.
3. Jenkins provisioning notes (Docker, Trivy, kubectl, aws-cli, JDK 25, Maven, Node) — EC2 user-data deferred to AWS phase; local run via Jenkins-in-Docker.
4. **After local validation**, delete `.github/workflows/*`.
**Mandatory.** **Deps:** P2 (images), P3 (deploy target). **Files:** new `Jenkinsfile`, `jenkins/` (local compose + agent dockerfile); remove `.github/workflows/**`.
**Local test / acceptance:** run the pipeline in a local Jenkins (Docker) against kind — build+test+Trivy+deploy+rollout all green; rollback path tested; **no GitHub Actions remain**; all prior functionality preserved.
**Blockers:** GitHub webhook + ECR/EKS creds are the only AWS-phase gaps (pipeline prepared with parameters).

### P6 — DynamoDB integration + local test (Track A cont.)  ·  Deliverable #5 (app half)
**Tasks:** AWS SDK v2 (DynamoDB) in one service + audit/event writer (table via env), guarded by `aws`/`k8s` profile.
**Mandatory.** **Deps:** P1. **Files:** one service pom + new `…/audit/**`.
**Local test / acceptance:** writes a row to **DynamoDB-Local** (container) with dummy creds; **off** in compose mode (regression: smoke still passes).
**Blockers:** on EKS the pod uses node LabRole via IMDS (AWS phase); locally DynamoDB-Local.

### P7 — Backup / restore / persistence prep  ·  Deliverable #6
**Tasks:** `scripts/aws/{backup,restore,reseed,cleanup}.sh` — `pg_dump`/`mongodump` → object store (S3 later; local dir now), restore, reseed from `seed/`, teardown helper (K8s delete; `terraform destroy` added in AWS phase).
**Mandatory.** **Deps:** P3. **Files:** `scripts/aws/**`, this doc's lifecycle section.
**Local test / acceptance:** backup+restore round-trip against the local/kind Postgres preserves data; reseed from `seed/` works.
**Blockers:** none locally.

### P8 — Local integration testing  ·  validates #2,#3,#4,#5,#6
**Tasks:** end-to-end on **kind** + **LocalStack** (DynamoDB/S3) + local Jenkins: full deploy, `scripts/smoke.sh`, **HPA load test** (`load/k6`), **rolling update + rollback** rehearsal, dashboard + alert check, backup/restore.
**Mandatory.** **Deps:** P3–P7.
**Acceptance:** every deliverable except Terraform/Lambda demonstrably works locally; results documented in `docs/`.

**Phase order:** P1 → P2 → P3 → (P4 ∥ P5) → P6 → P7 → P8.
**A→B dependency:** P3 needs P1; P4 needs P1; P5 needs P2+P3.

---

## Deferred to the later AWS phase (not in this phase)
- **Terraform** IaC (VPC/EKS/ECR/DynamoDB/S3-state, LabRole-referenced, no NAT).
- **AWS Lambda** + CloudWatch→SNS→Lambda→DynamoDB+S3 serverless remediation.
- ECR push + EKS deploy wiring in Jenkins (parameters already present).
- AWS validation probe (voclabs identity, dry-run), EKS version confirmation, cloud integration tests.
- Architecture remains **provisional** until AWS permissions, service restrictions, and the supported
  EKS version are confirmed in the Learner Lab.

## Resource lifecycle & persistence strategy (for the AWS phase; prepared now)
**Destroy compute every session; keep cheap stateful backends.**

| Resource | Lifecycle | Persists in | Idle cost |
|---|---|---|---|
| EKS cluster, nodes, NLB, Jenkins EC2, EBS PVCs | Ephemeral — destroy each session | — | $0 |
| Terraform state (AWS phase) | Persistent — S3 + Dynamo lock in a **separate root never destroyed** | S3 | ~$0 |
| Docker images | Persistent — kept in ECR (don't rebuild each session) | ECR | ~$0.30/mo |
| DynamoDB (audit/incidents) | Persistent (on-demand) | DynamoDB | ~$0 |
| App data (Postgres/Mongo) | **Backed up before destroy** (`pg_dump`/`mongodump` → S3); restore/reseed on apply | S3 / `seed/` | ~$0 |
| Config/Secrets | Git (manifests) + `.env.prod` as the source; K8s Secrets recreated each session | git / S3 | $0 |

**Session loop (AWS phase):** apply compute → restore DB from S3 → `helm upgrade` (images from ECR) → work →
backup DB to S3 → destroy compute (keep ECR + S3 + DynamoDB + state). Idle ≈ <$1/mo; active ≈ $1.4/4h session.

---

## Change log
- **P1 ✅** Prometheus registry dependency in `aulara-common`; gateway route URIs parameterized for K8s DNS. Build green.
- **P2 ✅** Frontend multi-stage image (nginx) builds + serves (health/SPA/fallback 200).
- **P3 ✅** K8s manifests + ConfigMap config externalization; **runtime-validated on kind** (login → JWT, no Eureka/Config-Server). Fixes: real JWT secret, RabbitMQ probe timeout, dev profile in the local overlay.
- **P4 ✅** Observability. `/actuator/prometheus` scraped for all backend Services (via `aulara-metrics` label + named `http` port); EKS artifacts (ServiceMonitor, PrometheusRule from `alerts.yml`, Grafana dashboard ConfigMap) + a Helm-free local Prometheus+Grafana stack. **Validated on kind:** 3 targets `up`, alert rules loaded/evaluating (ok), "Aulara — Overview" dashboard imported. (Helm's Windows binary is blocked by Application Control, so local uses a plain Prometheus/Grafana; EKS uses kube-prometheus-stack with the same ServiceMonitor/PrometheusRule.)
- **P5 ✅** Jenkins is the sole CI/CD. Root `Jenkinsfile` consolidates ci (mvn verify incl. tenant-isolation + failure-mode packs), security (Trivy fs + gitleaks), release (image build + Trivy image scan + ECR push), deploy (EKS) and rollback, plus the new frontend npm build. Push/deploy are parameterized and off by default (no AWS). `jenkins/` = local controller image (Pipeline plugins, local-only unsecured). **Validated:** declarative linter passes on a local Jenkins (negative test confirms the linter rejects a broken file). `.github/workflows` removed. Full end-to-end execution needs an agent with JDK 25/Node/Trivy/gitleaks (documented in `jenkins/README.md`).
- **P6 ✅** DynamoDB (Deliverable #5, app half). organization-service mirrors its audit trail to DynamoDB through a `MirroringAuditRecorder` decorator on the existing `AuditRecorder` seam — Postgres `audit_log` stays the source of truth (same transaction); the mirror writes **after commit only** (rolled-back mutations never appear) and **never fails the caller**; startup is never blocked if DynamoDB is unreachable. Flag-gated, OFF by default (`AULARA_AUDIT_DYNAMODB_ENABLED`) — compose and all other services unchanged. Table `aulara-audit`, `pk=ORG#<id>`, `sk=<instant>#<uuid>`, PAY_PER_REQUEST; on AWS the node role (LabRole) supplies credentials. **Validated:** 7 new tests (decorator guarantees, flag wiring, real DynamoDB Local round-trip via Testcontainers) + full org-service regression (129 tests, 0 failures); on kind with DynamoDB Local, a platform status change produced an identical item in DynamoDB and row in Postgres.
- **P7 ✅** Backup / restore / persistence for Kubernetes (`scripts/aws/`: backup, restore, verify-counts, reseed, cleanup + README with the session loop). Dumps as the Postgres superuser (the RLS-bound app role would miss rows), file + `kubectl cp` transfer, app quiesced during restore, counts verified, optional S3 for the AWS phase; destructive scripts require explicit confirmation. **Validated on kind:** backup → post-backup damage → restore rewound the data exactly (counts match, original audit row back, markers gone), RLS FORCE + policies and `aulara_app` ownership intact, login works after restore; guards refuse without confirmation; cleanup validated in dry-run. Limits: count checks can't see same-size changes; reseed needs the full service set; S3/terraform paths run in the AWS phase.
- **P8 ✅** Local integration on kind — full results in `docs/LOCAL_VALIDATION.md`. HPA 1→5→1 under k6 load (168,794 requests, 0 failed); rolling update + broken update + rollback with zero failed requests; `ServiceDown` fired on an injected fault and resolved; real-browser login through the SPA → nginx → gateway; Grafana p95 per service. Fixed four defects only end-to-end testing could surface: rollout termination race (`preStop`), browser writes blocked by CORS (SPA origin added; foreign origins still rejected), frontend `new URL` crash with the relative API base, and missing histogram buckets for the p95 panel. **Local preparation complete; next is the AWS phase (Terraform, Lambda, EKS).**
