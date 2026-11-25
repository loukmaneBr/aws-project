# Aulara — API Documentation (OpenAPI / Swagger)

Every domain service serves its own OpenAPI 3 document and Swagger UI (springdoc):

| Service | Swagger UI (direct, dev) | OpenAPI JSON |
|---|---|---|
| user-service | http://localhost:8081/swagger-ui.html | http://localhost:8081/v3/api-docs |
| course-service | http://localhost:8082/swagger-ui.html | http://localhost:8082/v3/api-docs |
| session-service | http://localhost:8083/swagger-ui.html | http://localhost:8083/v3/api-docs |
| subscription-service | http://localhost:8084/swagger-ui.html | http://localhost:8084/v3/api-docs |
| payment-service | http://localhost:8085/swagger-ui.html | http://localhost:8085/v3/api-docs |
| notification-service | http://localhost:8086/swagger-ui.html | http://localhost:8086/v3/api-docs |
| organization-service | http://localhost:8087/swagger-ui.html | http://localhost:8087/v3/api-docs |

Notes:
- The docs endpoints live outside `/api/**`, so the gateway does not proxy them — open them against
  the service ports directly (fine in dev/demo; in production keep the services on the internal
  network and export the JSON instead).
- To export a machine-readable spec: `curl http://localhost:<port>/v3/api-docs > <service>.json`
  while the service is running.
- Infra services (config-server, discovery-server, api-gateway) expose no business API and carry
  no springdoc on purpose; the gateway's route table is documented in its `application.yml` and in
  [DASHBOARDS.md](DASHBOARDS.md), which maps every UI screen to the gateway-side calls.
- When calling through the gateway (`:8080`), everything under `/api/**` requires
  `Authorization: Bearer <JWT>` **except** the open surfaces: `POST /api/users/login`,
  `POST /api/users/refresh`, password recovery (`/api/users/forgot-password`, `/reset-password`),
  the center **signup** funnel (`POST /api/signup*`), and the **public school directory**
  (`GET /api/public/schools*`). See the gateway `application.yml` open-path list and
  [FRONTEND_GUIDE.md](FRONTEND_GUIDE.md) §4.
- **organization-service** (port 8087, added Phase 17+) serves four route groups through the gateway:
  the tenant surface (`/api/organization/**`), the public directory (`/api/public/**`), the signup
  funnel (`/api/signup/**`), and the cross-tenant platform console (`/api/platform/**`). Bulk import
  (`/api/users/imports/**`) is on user-service; scheduling depth (`/api/rooms`, `/api/holidays`,
  `/api/schedule-templates`, `/api/generation`) on session-service; receivables (`/api/charges`,
  `/api/receivables`, `/api/receipts`, `/api/finance`) on payment-service.

## Cross-cutting contracts (audited in Step 18)

- **Error envelope** — every service returns the same `ApiError` JSON
  (`timestamp, status, message, path[, fieldErrors]`), enforced by a shared
  `@RestControllerAdvice` base class in `aulara-common`.
- **Resilience** — every cross-service REST call goes through a declarative client wrapped in a
  Resilience4j circuit breaker with explicit connect (2s) / read (3s) timeouts; downstream outages
  fail fast with 503, never hang, and never silently skip validation
  (course→user; session→course/subscription/user; subscription→user; payment→subscription/user;
  notification→user).
- **Events** — every publish and consume is logged; queue topology (including dead-lettering into
  `tutoring.events.dlq`) comes from the shared `EventTopology` factory.
