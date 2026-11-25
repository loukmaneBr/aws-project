# Deployment (BUILD_PLAN_V3 Phase 28)

Target: **a single Linux VM running Docker Compose**, against a **managed PostgreSQL** (ADR-010:
boring-first, PITR, no Kubernetes). Phase 28 landed in three PRs:

- **PR-A** — GHCR image publishing, the compose dev/staging/prod overlay mechanism.
- **PR-B** — deploy + rollback workflow, smoke suite, secret store.
- **PR-C** — real backups (managed-PG PITR + rehearsed restore), the D4 infra-trio checkpoint. (The full
  go-live runbook / on-call binder is Phase 30.)

**What you provision** (needs your accounts/credentials — not in this repo): the VM, the managed
Postgres instance (with PITR), the domain + TLS, and the real secret values. Everything else — images,
compose topology, workflows, runbooks — is here.

## Images

One parameterized `Dockerfile` builds every service (`--build-arg SERVICE=<svc>` copies that module's
jar onto a JRE base). The **Release workflow** (`.github/workflows/release.yml`) turns a version tag
into published images:

```
git tag v1.4.0 && git push origin v1.4.0
```

→ builds the jars, then for each of the ten services builds, **SBOMs (Syft)**, **scans (Trivy)** and
pushes `ghcr.io/loukmanebr/aulara-<service>:v1.4.0` (and `:latest`) to GHCR. Auth is the built-in
`GITHUB_TOKEN` (no secrets to set). The scan is **non-blocking here** — it uploads SBOM + report
artifacts that Phase 29 turns into an enforced fail-on-critical gate.

## Environments

Three environments, **one overlay mechanism** — dev is the base compose; staging and prod are the base
plus the deploy overlay, and differ from each other **only by `--env-file`** (ADR-010: divergence limited
to env values by construction).

| Env | Command | Postgres | Images |
|---|---|---|---|
| dev | `docker compose up -d --build` | local `postgres` container | built locally (`:local`) |
| staging | `docker compose --env-file .env.staging -f docker-compose.yml -f docker-compose.deploy.yml up -d` | **managed** (external) | pulled from GHCR |
| prod | `docker compose --env-file .env.prod -f docker-compose.yml -f docker-compose.deploy.yml up -d` | **managed** (external) | pulled from GHCR |

Copy `.env.deploy.example` to `.env.staging` and `.env.prod` (both gitignored) and fill in the real
values — image tag, managed-PG host/credentials, JWT secret, admin seed, CORS origin, OTLP collector
endpoints. In prod those secret values come from the secret store (PR-B), not a plaintext file.

### Deployed topology (staging/prod)

The `docker-compose.deploy.yml` overlay changes the dev base into a deployable shape:

- **Postgres is managed** — the local `postgres` container is profiled out; every service reads
  `POSTGRES_HOST` (your managed instance, which is where PITR lives).
- **Mongo / RabbitMQ / Redis are containerized** with **persistent named volumes**; Redis runs with
  append-only persistence.
- **Images are pulled** from GHCR (`IMAGE_PREFIX`/`IMAGE_TAG`), never built, with `pull_policy: always`.
- **Only the gateway publishes a host port** — every other service is reachable only on the internal
  compose network (the Phase-29 "unreachable except via the gateway" posture, by construction). Terminate
  TLS in front of the gateway (a reverse proxy / Caddy) on the VM.
- **Java services run the `prod` profile** — structured JSON logs and OTLP export (Phase 27) switch on.
- `restart: always` on everything.

Validate a change to the compose files before shipping:

```bash
docker compose --env-file .env.deploy.example -f docker-compose.yml -f docker-compose.deploy.yml config
```

## Deploy, rollback & smoke (PR-B)

A version tag drives the whole pipeline. **Release images** (PR-A) publishes the images; **Deploy**
(`deploy.yml`) then, on the same tag, deploys to staging and smoke-tests:

```
tag v1.4.0 ──▶ Release images (build+scan+push to GHCR)
           └─▶ Deploy › staging  (scp compose+scripts to the VM › deploy-remote.sh › smoke.sh)
                       › production  (needs staging; MANUAL approval; dormant until PROD_DEPLOY_ENABLED=true)
```

- **`scripts/deploy-remote.sh`** runs on the VM: (optionally decrypts the env-file), `docker compose
  pull`, `up -d`, then the smoke suite. The same script powers deploy and rollback.
- **`scripts/smoke.sh`** — the post-deploy gate through the public gateway: gateway health `UP` → login
  (`POST /api/users/login`) → one **write path** (`POST /api/organization/branches`). Non-2xx fails the
  deploy. Runs locally against dev too: `BASE_URL=http://localhost:8080 SMOKE_EMAIL=… SMOKE_PASSWORD=… ./scripts/smoke.sh`.
- **Rollback = redeploy the previous tag** (`rollback.yml`, manual): pick the environment and the
  last-known-good tag; it pulls those images and brings the stack up + smoke. Target: revert in
  < 10 min.
- **Production is dormant** until Phase 30 — the `production` job needs a manual approval (GitHub
  Environment) *and* `PROD_DEPLOY_ENABLED=true`.

Per-environment config lives in GitHub Environments **staging** / **production**:

| Kind | Names |
|---|---|
| secrets | `DEPLOY_HOST`, `DEPLOY_USER`, `DEPLOY_SSH_KEY`, `GHCR_PULL_TOKEN` |
| vars | `DEPLOY_DIR`, `DEPLOY_ENV_FILE` (`.env.staging` / `.env.prod`), `GATEWAY_PORT`, `PROD_DEPLOY_ENABLED` |

## Secrets (PR-B)

No secret is a plaintext file at rest outside dev. Deployed env-files are **SOPS-encrypted (age)** in
`secrets/.env.<env>.sops` (committed encrypted) and decrypted **on the VM** at deploy time by
`deploy-remote.sh`; the `.gitignore` in `secrets/` blocks any decrypted plaintext from being committed.
Full inventory, one-time setup, and the rotation runbook: **[SECRETS.md](SECRETS.md)**.

## Backups & restore (PR-C)

Postgres is on **managed PITR** (RPO ≤ 15 min); Mongo gets a nightly `scripts/backup.sh` dump; Redis and
RabbitMQ persist across restarts via volumes. The **restore rehearsal** (RTO ≤ 4 h) rebuilds staging from
backups alone and proves it with `scripts/restore-verify.sh` (an exact row-count sweep, diffed pre/post)
plus the smoke suite. Full inventory + the rehearsal runbook: **[BACKUPS.md](BACKUPS.md)**. The Phase-02
`pg_dump` stopgap is **superseded** (dev-only now).

## D4 infra-trio checkpoint (PR-C)

ADR-010's bound trigger: at first deployment, re-evaluate config-server / discovery (Eureka) / gateway on
a single VM. **Decision: keep all three** — the gateway is the security boundary, config-server centralizes
config cheaply, and folding Eureka (the one real fold candidate on Compose DNS) isn't worth the rewiring
risk yet. Rationale + the revisit trigger: **[ADR-D4-infra-trio.md](ADR-D4-infra-trio.md)**.

---

**Phase 28 is complete**: GHCR images + compose overlays (PR-A), the tag→staging→smoke deploy with
rollback + SOPS secrets (PR-B), and real backups + the D4 checkpoint (PR-C). What remains is operator
work on live infra — provision the VM, managed PG, domain/TLS; set the GitHub Environment secrets/vars;
encrypt the env-files; run the deploy and the restore rehearsal. Production cutover itself is Phase 30.
