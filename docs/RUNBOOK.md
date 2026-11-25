# On-call runbook (BUILD_PLAN_V3 Phase 30)

The founder's 2 a.m. page-binder. This is an **index of plays**, not a re-write — each play names the
symptom, the first action, and the authoritative doc for the detail. Keep it short enough to act from.

**SLO:** 99.5 % availability (initial, per council). **Trust boundary:** the gateway is the only public
surface; everything else is internal-only ([SECURITY.md](SECURITY.md)).

## First response (any page)

1. **Is the front door up?** `curl -fsS https://<domain>/actuator/health` → expect `{"status":"UP"}`.
   Liveness vs readiness are split (Phase 27) — a service can be *live* but *not ready* (a dependency is
   down). Check per-service readiness on the internal network if the gateway is up but calls 5xx.
2. **What does the dashboard say?** SLO + error-rate + latency panels ([DASHBOARDS.md](DASHBOARDS.md));
   which alert fired ([alerts config](../monitoring/alerts.yml) → play table below).
3. **Find the request.** Every request/log carries a `correlationId` and one trace
   ([OBSERVABILITY.md](OBSERVABILITY.md)); filter logs by it before guessing.
4. **Decide: mitigate or roll back.** A regression that started at a deploy → **roll back first, diagnose
   after** (play D). A dependency outage → the relevant play below.

## Plays

| # | Symptom | First action | Detail |
|---|---|---|---|
| A | Gateway 5xx spike / API unavailable | confirm which service (readiness); if deploy-linked → **play D**; else restart the unhealthy service (`docker compose … up -d <svc>`) | [DEPLOYMENT.md](DEPLOYMENT.md) |
| B | A service not *ready* | check its declared deps (its DB / broker / Redis); readiness lists the failing one. Fix the dep; readiness self-clears | [OBSERVABILITY.md](OBSERVABILITY.md) |
| C | Broker (RabbitMQ) down / events not flowing | **do nothing destructive** — publishers retain via the **outbox** and the republisher drains on recovery (lossless, proven by the failure-mode pack). Bring the broker back; watch the outbox depth fall | [OBSERVABILITY.md](OBSERVABILITY.md) |
| D | Bad deploy | **Rollback = redeploy the previous tag**: run `rollback.yml` (manual), pick the env + last-known-good tag → pull + up + smoke. Target < 10 min | [DEPLOYMENT.md](DEPLOYMENT.md) |
| E | DLQ filling (email or a consumer) | inspect the DLQ; a provider outage parks messages without blocking the bell. Drain/replay after the cause clears | [EMAIL.md](EMAIL.md) |
| F | Postgres data loss / corruption | restore from **managed PITR** (RPO ≤ 15 min) to the target timestamp; re-point `POSTGRES_HOST`; verify with `scripts/restore-verify.sh` (row-count sweep) + `scripts/smoke.sh`. RTO ≤ 4 h (rehearsed) | [BACKUPS.md](BACKUPS.md) |
| G | Mongo (notifications) loss | `mongorestore --archive --drop` from the nightly `scripts/backup.sh` dump | [BACKUPS.md](BACKUPS.md) |
| H | Secret / signing-key compromise | rotate the SOPS env secret ([SECRETS.md](SECRETS.md)); for the JWT key use the **dual-accept rotation runbook** (no forced re-login) | [SECURITY.md](SECURITY.md) |
| I | Abuse / auth-flood alert | per-IP login/refresh/signup limits + per-user-per-org write ceiling already return 429; confirm the limiter (Redis) is up; tighten limits if needed | [SECURITY.md](SECURITY.md) |
| J | Data-subject / offboarding request | run the export or the dual-control offboarding pipeline; never hard-delete ad hoc | [DATA_PROTECTION.md](DATA_PROTECTION.md), [OFFBOARDING.md](OFFBOARDING.md) |
| K | A nightly/generator job missed its window | check `job_runs` (duration + outcome); re-trigger the on-demand endpoint; jobs are idempotent (safe to re-run) | [SCHEDULING.md](SCHEDULING.md) |

## Alert → play

Alerts are defined in `monitoring/alerts.yml` (Phase 27). Map the firing alert to its play: availability/5xx → A/D;
readiness-down → B; broker-down / outbox-growing → C; DLQ-depth → E; DB-down → F/G; latency-SLO-breach →
A then the perf fix-pass ([PERFORMANCE.md](PERFORMANCE.md)); job-overrun → K.

## Quick commands

```bash
# health (public)
curl -fsS https://<domain>/actuator/health | jq .status

# smoke after any intervention (health → login → one write)
BASE_URL=https://<domain> SMOKE_EMAIL=<admin> SMOKE_PASSWORD=<pw> ./scripts/smoke.sh

# rollback: trigger rollback.yml with {environment, tag=<last-good>}  (GitHub Actions → Run workflow)

# restore verification (row-count sweep, diff pre/post)
./scripts/restore-verify.sh > /tmp/after.txt && diff /tmp/before.txt /tmp/after.txt
```

## Escalation

Single-operator MVP: the founder is primary on-call. Record every incident (time, symptom, play, elapsed,
outcome) in the ops log — the same attestation format as the restore rehearsal. Anything touching the real
centre's money or data and not covered by a play above: **stop, snapshot, and diagnose read-only** before
acting.
