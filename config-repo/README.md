# config-repo — Aulara configuration source of truth

Served to every service by **config-server** (port 8888). Layout:

| File | Scope |
|---|---|
| `application.yml` | Shared defaults merged into **every** service |
| `<service>.yml` | Per-service config (wins over the shared file on conflicts) |

## How it is served

- **Default (`native` profile):** config-server serves this directory directly from disk
  (`CONFIG_REPO_PATH`, default `file:./config-repo` — run the server from the repo root).
  Dev-friendly: edits are visible on the next fetch without a commit.
- **Production (`git` profile):** set `SPRING_PROFILES_ACTIVE=git` and `CONFIG_GIT_URI`
  (plus optional `CONFIG_GIT_LABEL`, `CONFIG_GIT_SEARCH_PATHS`) to serve committed state
  from a Git remote instead.

## Inspect what a service receives

```bash
curl http://localhost:8888/user-service/default
```

The response merges `user-service.yml` + `application.yml` (per-service source listed first = higher precedence).

## How services consume it (wired per service from Step 4 onward)

```yaml
spring:
  config:
    import: "optional:configserver:${CONFIG_SERVER_URI:http://localhost:8888}"
  cloud:
    config:
      fail-fast: true      # in containers: fail + retry instead of silently starting unconfigured
      retry:
        max-attempts: 12
        initial-interval: 2000
```

## Secrets policy

No secrets are committed. Every sensitive value is an `${ENV_VAR:dev-default}` placeholder —
real values come from the environment (docker-compose `.env` in Step 14). The committed JWT
secret default is **dev-only** and must be overridden with `JWT_SECRET` outside local dev.

| Variable | Used by | Purpose |
|---|---|---|
| `POSTGRES_HOST/PORT/USER/PASSWORD` | user, course, session, subscription, payment | PostgreSQL connection |
| `MONGODB_URI` | notification | MongoDB connection |
| `RABBITMQ_HOST/PORT/USER/PASSWORD` | session, subscription, notification | Event bus |
| `REDIS_HOST/PORT` | api-gateway, user | JWT blacklist |
| `JWT_SECRET`, `JWT_EXPIRY_HOURS` | api-gateway, user | Token signing/validation (access token life, default 1h) |
| `REFRESH_TTL_DAYS`, `REFRESH_MAX_DEVICES` | user | Refresh-token life (30d) and live families per user (5) — see `docs/AUTH.md` |
| `PLATFORM_JWT_EXPIRY_HOURS` | organization | Platform-admin token life (24h; separate from tenant tokens by design) |
| `CORS_ALLOWED_ORIGINS` | api-gateway | Browser allow-list; **empty means no origin is allowed** |
| `AULARA_BOOTSTRAP_ADMIN_EMAIL/_PASSWORD/_NAME` | user | First-run ADMIN seed (no public registration) |
| `EUREKA_URI` | all registrants | Service registry location |
