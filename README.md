# Aulara

Backend platform for managing **tutoring / academic-support / language-learning centers** —
students (adult & minor), parents, teachers, and administration; courses, sessions, attendance,
subscriptions, manual payments, and automated parent notifications.

> Server & backend only. Built as independently deployable Spring Boot microservices.
> **Payments are recorded manually by the office — there is no online/card payment gateway.**

## Tech stack

| Area | Choice |
|---|---|
| Language | Java 25 (LTS) |
| Framework | Spring Boot 4.1.0 / Spring Framework 7 |
| Cloud | Spring Cloud 2025.1.2 (Gateway, LoadBalancer; Config and Eureka clients disabled on Kubernetes) |
| Build | Maven (multi-module) + Maven Wrapper |
| Datastores | PostgreSQL (relational services), MongoDB (notifications) |
| Messaging | RabbitMQ (event bus) |
| Cache | Redis (JWT blacklist) |
| Deployment | Docker images on Amazon EKS (Terraform, Jenkins, Kustomize) |

## Architecture (8 services)

| Service | Type | Port | Datastore |
|---|---|---|---|
| `api-gateway` | Infra | 8080 | — |
| `organization-service` | Domain (control plane) | 8087 | PostgreSQL |
| `user-service` | Domain | 8081 | PostgreSQL |
| `course-service` | Domain | 8082 | PostgreSQL |
| `session-service` | Domain | 8083 | PostgreSQL |
| `subscription-service` | Domain | 8084 | PostgreSQL |
| `payment-service` | Domain | 8085 | PostgreSQL |
| `notification-service` | Domain | 8086 | MongoDB |

Plus the shared library `aulara-common` (event contracts, error envelope, security helpers).

See **[BUILD_PLAN_V2.md](BUILD_PLAN_V2.md)** for the full 20-step delivery plan (complete system).

## Prerequisites

- **JDK 25** (`java -version` → 25.x)
- **Docker** only to build images; the AWS environment is run from AWS CloudShell
- Maven is **not required globally** — use the bundled wrapper (`./mvnw`)

## Build

```bash
# Linux/macOS
./mvnw -B verify

# Windows (PowerShell / cmd)
.\mvnw.cmd -B verify
```

## Deploy on AWS (Learner Lab)

The whole environment is started and stopped from AWS CloudShell:

```bash
./scripts/aws/lab.sh up dev|demo   # Terraform + cluster add-ons; Jenkins then builds and deploys the app
./scripts/aws/lab.sh down          # verified backup to S3, then delete everything billed by the hour
```

Step by step: [docs/LAB_RUNBOOK.md](docs/LAB_RUNBOOK.md). How it works: [docs/technical/](docs/technical/).
No backup to restore? `./scripts/aws/reseed.sh` loads the demo dataset through the API.

Screen-by-screen API usage is documented in [docs/DASHBOARDS.md](docs/DASHBOARDS.md).

## Run a single service (dev)

```bash
./mvnw -pl user-service spring-boot:run
# health check
curl http://localhost:8081/actuator/health
```

## Project status

**v1.0.0 — complete.** All 20 build steps delivered and verified: 8 services, 4 roles with
row-level security, the full event fabric (10 event types, DLQ-protected), 130+ integration tests
against real PostgreSQL/MongoDB/RabbitMQ/Redis, deployed on Amazon EKS by `scripts/aws/lab.sh` and Jenkins.

**Building a UI? Start here → [docs/FRONTEND_GUIDE.md](docs/FRONTEND_GUIDE.md)** — the single
source of truth for frontend developers: auth model, every endpoint with request/response shapes,
error semantics, permissions matrix, state machines, and per-screen recipes.

More docs: build history [BUILD_PLAN_V2.md](BUILD_PLAN_V2.md) · client walkthrough
[docs/DEMO.md](docs/DEMO.md) · screen-to-API map [docs/DASHBOARDS.md](docs/DASHBOARDS.md) ·
OpenAPI/Swagger [docs/API.md](docs/API.md).

## License

Proprietary — © Aulara. All rights reserved.
