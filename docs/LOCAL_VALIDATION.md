# Local validation report (P1–P8) — Aulara on Kubernetes, before AWS

All results below were produced on a local **kind** cluster (Kubernetes v1.37, Docker Desktop 7.6 GB) with no
AWS Learner Lab spend. Because of RAM, the cluster runs the representative subset
(`deploy/k8s/overlays/local-subset`): Postgres, Redis, RabbitMQ, DynamoDB Local, api-gateway,
organization-service, user-service, frontend, plus Prometheus + Grafana. The full 13-pod fleet runs on EKS.

## The seven Expected Deliverables

| # | Deliverable | Proven locally | Remaining for the AWS phase |
|---|---|---|---|
| 1 | **IaC (Terraform)** | — (deferred by decision) | VPC no-NAT, EKS (version confirmed in-lab), ECR, DynamoDB, S3 state/backups, LabRole data sources |
| 2 | **Jenkins CI/CD** | `Jenkinsfile` (replaces all 5 GH Actions + frontend build) passes Jenkins' declarative linter; broken copy rejected | Agent image with JDK 25/Node/Trivy/gitleaks/aws-cli/kubectl; GitHub webhook; ECR push + EKS deploy stages turned on |
| 3 | **Kubernetes orchestration** | Deployments/StatefulSets/Services, liveness+readiness probes, **HPA 1→5→1 under k6 load (168,794 req @ ~839/s, 0 failed, p95 104 ms)**, **rolling update + failed update + rollback with 0 errors over 156 probes** | Full fleet on 2× t3.large; NLB for the frontend |
| 4 | **Observability** | `/actuator/prometheus` on every backend; 3 targets `up`; HPA replicas auto-discovered; alert rules loaded; **`ServiceDown` fired on an injected fault and resolved after removal**; Grafana dashboard renders p95 latency per service | kube-prometheus-stack with **gp3 persistent volumes**, the ServiceMonitor/PrometheusRule from `deploy/k8s/monitoring`, CloudWatch comparison |
| 5 | **Managed & serverless** | App ↔ DynamoDB: audit mirror (post-commit, failure-isolated, flag-gated) — Testcontainers round-trip + in-cluster item identical to the Postgres audit row | Real DynamoDB table via IaC; CloudWatch alarm → SNS → Lambda → DynamoDB `incidents` + S3 (deferred) |
| 6 | **Security & FinOps** | Only the frontend is externally exposed; secrets in K8s Secrets (dev values only); default AWS credential chain (no static keys); CORS fail-closed preserved (foreign origin → 403); backup → damage → restore round-trip exact with RLS + ownership intact; teardown script with confirmation guard + dry-run | LabRole everywhere, real secret store, S3 backups, `terraform destroy` each session |
| 7 | **Documentation & defense** | `docs/DEPLOYMENT_ROADMAP.md`, this report, `jenkins/README.md`, `deploy/k8s/monitoring/README.md`, `scripts/aws/README.md`; the findings below are post-mortem material | Demo video (5–8 min), 1-page blameless post-mortem, live defense |

## Defects found by validating (not by reading) — and fixed

Each would have broken the AWS deployment; each was invisible to unit tests and to `curl`-only checks.

| Found in | Symptom | Root cause | Fix |
|---|---|---|---|
| P3 | Backends crash-loop | App refuses the committed dev JWT key outside dev/test | Real secret in the K8s Secret |
| P3 | RabbitMQ never Ready → backends can't connect | `rabbitmq-diagnostics ping` (~4 s) > default 1 s probe timeout → pod excluded from Service endpoints | `timeoutSeconds: 10` |
| P3 | user-service crash | Bootstrap-admin seeding needs the default-org fallback (dev/test only) | `SPRING_PROFILES_ACTIVE=dev` in the **local** overlay only |
| P8 | 1 failed request per rollout | Termination race: SIGTERM arrives while the pod is still in endpoints | `preStop: sleep 5` on every workload → 0 errors |
| P8 | Every browser write → 403 | Browsers send `Origin` on POST even same-origin; gateway CORS allow-list didn't include the SPA's origin | `CORS_ALLOWED_ORIGINS` = SPA public origin (per environment); foreign origins still 403 |
| P8 | Every browser API call failed before leaving the page | `new URL('/api/…')` throws with the relative API base the container build uses | `new URL(path, window.location.origin)` — absolute bases unchanged |
| P8 | Dashboard p95 panel always empty | Micrometer doesn't publish histogram buckets by default | `MANAGEMENT_METRICS_DISTRIBUTION_PERCENTILESHISTOGRAM_HTTP_SERVER_REQUESTS=true` (K8s values) |

## AWS-phase carry-overs (from this validation)
- EKS overlay: gp3 StorageClass, `CORS_ALLOWED_ORIGINS` = NLB DNS / domain, **no** dev profile, platform-admin only, real secrets, ECR image refs, DynamoDB enabled without endpoint override.
- metrics-server is required for the HPA (EKS add-on).
- Architecture stays provisional until permissions, service restrictions and the supported EKS version are confirmed in the lab.
