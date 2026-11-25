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
| Cloud | Spring Cloud 2025.1.2 (Config, Eureka, Gateway, LoadBalancer) |
| Build | Maven (multi-module) + Maven Wrapper |
| Datastores | PostgreSQL (relational services), MongoDB (notifications) |
| Messaging | RabbitMQ (event bus) |
| Cache | Redis (JWT blacklist) |
| Containers | Docker + Docker Compose |

## Architecture (10 services)

| Service | Type | Port | Datastore |
|---|---|---|---|
| `config-server` | Infra | 8888 | — |
| `discovery-server` (Eureka) | Infra | 8761 | — |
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
- **Docker Desktop** (for datastores/broker and full-system run; added in Step 14)
- Maven is **not required globally** — use the bundled wrapper (`./mvnw`)

## Build

```bash
# Linux/macOS
./mvnw -B verify

# Windows (PowerShell / cmd)
.\mvnw.cmd -B verify
```

## Run the whole system (Docker Compose)

```bash
cp .env.example .env          # then edit the secrets
./mvnw -B package -DskipTests # build the 9 service jars
docker compose up -d --build  # stores/broker -> config -> discovery -> gateway -> services
```

When everything is healthy: Eureka dashboard http://localhost:8761 · gateway http://localhost:8080 ·
Swagger UIs per service (see [docs/API.md](docs/API.md)) · RabbitMQ UI http://localhost:15672 (guest/guest).

Log in through the gateway with the bootstrap admin from your `.env`, or load a demo dataset:

```bash
ADMIN_EMAIL=admin@aulara.local ADMIN_PASSWORD=admin-change-me ./scripts/seed-demo.sh
```

Screen-by-screen API usage is documented in [docs/DASHBOARDS.md](docs/DASHBOARDS.md).

## Run a single service (dev)

```bash
./mvnw -pl user-service spring-boot:run
# health check
curl http://localhost:8081/actuator/health
```

## Project status

**v1.0.0 — complete.** All 20 build steps delivered and verified: 9 services, 4 roles with
row-level security, the full event fabric (10 event types, DLQ-protected), 130+ integration tests
against real PostgreSQL/MongoDB/RabbitMQ/Redis, and a one-command Docker Compose bring-up with
seed data.

**Building a UI? Start here → [docs/FRONTEND_GUIDE.md](docs/FRONTEND_GUIDE.md)** — the single
source of truth for frontend developers: auth model, every endpoint with request/response shapes,
error semantics, permissions matrix, state machines, and per-screen recipes.

More docs: build history [BUILD_PLAN_V2.md](BUILD_PLAN_V2.md) · client walkthrough
[docs/DEMO.md](docs/DEMO.md) · screen-to-API map [docs/DASHBOARDS.md](docs/DASHBOARDS.md) ·
OpenAPI/Swagger [docs/API.md](docs/API.md).

## License

Proprietary — © Aulara. All rights reserved.
