# Performance validation (BUILD_PLAN_V3 Phase 30)

Prove the backend under a realistic load, fix what the numbers reveal, and keep the rig as a repeatable
tool — not a one-off. This is the measurement half of Phase 30; the go-live half is in
[DEPLOYMENT.md](DEPLOYMENT.md), [CUTOVER.md](CUTOVER.md), and [RUNBOOK.md](RUNBOOK.md).

## The rig

[`load/k6/aulara-load.js`](../load/k6/aulara-load.js) is a [k6](https://k6.io) script that models the
**honest daily profile** of a tutoring centre through the **public gateway** — the same path a real
client uses. Each slice is a k6 *scenario*; the script's `thresholds` encode the targets below, so a run
either meets them (exit 0) or fails loudly (non-zero — usable as a CI/staging gate).

| Scenario | Models | Endpoint |
|---|---|---|
| `morning_login` | the morning login burst (ramping arrival rate) | `POST /api/users/login` |
| `schedule_read` | staff reading today's schedule | `GET /api/sessions?scope=today` |
| `bell_poll` | the per-desk "bell" delta poll — the known N×polling cost | `GET /api/sessions?updatedAfter=…` |
| `signup_trickle` | the open signup funnel | `POST /api/signup` |
| `attendance_view` *(opt)* | desks opening a session roster | `GET /api/sessions/{id}/attendance` |
| `payment_record` *(opt)* | recording money at the desk | `POST /api/payments` |

The bell poll is the dominant background load: `DESKS × (60 / POLL_INTERVAL_S)` requests per minute. The
two write-heavy scenarios stay **off** until you hand them a pool of seeded ids (they write real rows), so
a plain run needs only a login.

## Targets (documented, not sacred)

Initial targets for one busy centre at the seeded pool scale. Tune them with the first staging numbers and
record the revision here — the point is a published, defended number, not a guess frozen forever.

| Metric | Target | Why |
|---|---|---|
| `POST /api/users/login` p95 | < 500 ms | dominated by bcrypt; the morning burst is the worst case |
| `GET /api/sessions` (schedule) p95 | < 300 ms | org-led index `idx_sessions_org_start` |
| bell-poll delta p95 | < 200 ms | must stay an indexed range scan on `(organization_id, updated_at)` |
| `GET …/attendance` p95 | < 300 ms | org-scoped roster read |
| `POST /api/payments` p95 | < 400 ms | ledger insert + receipt-counter row lock |
| `POST /api/signup` p95 | < 500 ms | open funnel, throttled |
| `http_req_failed` | < 1 % (≈ 0) | correctness under load, not just latency |

**Follow-through items the run must also answer** (from earlier phases that deferred proof to here):

- **RLS overhead** (Phase 29) — run the read scenarios with `aulara.rls.enabled` off vs. on and record the
  p95 delta. The `set_config` per borrow + the indexed policy predicate should be single-digit-ms; publish
  the actual number so enabling RLS in prod is an informed flip.
- **Receipt-counter contention** (Phase 20) — under `payment_record`, the per-org counter row lock is the
  serialization point for receipt numbering. Watch p95 and lock waits as `PAYMENT_RPM` climbs.
- **Bell-poll cost** (the council's 30–60 s contract) — the N×polling load is real; if the numbers demand
  it, add `ETag`/`Cache-Control` on the delta endpoint (SSE stays deferred by decision). Document if done.
- **Job windows** — the generator + nightly jobs must finish inside their windows at pool scale; check the
  `job_runs` durations (Phase 27 metrics) after a run.

## Seeding

The rig needs a reachable stack with at least the bootstrap admin. For the read/auth scenarios that is
enough. For the optional write scenarios, seed a demo dataset and read back the ids:

```bash
# 1. bring the stack up and seed one org's worth of data
docker compose up -d --wait
BASE=http://localhost:8080 ./scripts/seed-demo.sh

# 2. discover ids for the optional write scenarios (example)
TOKEN=$(curl -s localhost:8080/api/users/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@aulara.local","password":"admin-change-me"}' | jq -r .token)
curl -s "localhost:8080/api/sessions?scope=today" -H "Authorization: Bearer $TOKEN" | jq '[.[].id]'
```

At staging scale the plan calls for a **seeded pool** (~50 orgs — one Scenario-A-sized, the rest
Scenario-B). Provisioning that pool is an operator step (platform-admin API per org); the rig targets
whatever pool exists and does not assume a specific size.

## Running

```bash
k6 run -e BASE_URL=http://localhost:8080 \
       -e ADMIN_EMAIL=admin@aulara.local -e ADMIN_PASSWORD=admin-change-me \
       -e DURATION=2m -e DESKS=8 -e POLL_INTERVAL_S=45 \
       load/k6/aulara-load.js
```

Knobs (all `-e`): `DURATION`, `DESKS`, `POLL_INTERVAL_S`, `SCHEDULE_RPS`, `LOGIN_PEAK_RPS`, `SIGNUP_RPS`.
Switch on the write scenarios by supplying pools: `SESSION_IDS=12,13,14` and
`PAYMENT_ROWS="900:20,901:21"` (`subscriptionId:studentId`). k6 prints a per-scenario summary and the
threshold pass/fail; export raw samples with `--out json=run.json` for a report.

## Acting on findings — the fix pass

Findings land as **ordinary PRs with a re-run proving them**, not ad-hoc tweaks:

- **N+1 / slow query** → confirm with `pg_stat_statements` (top total-time), fix the query or add the
  index, re-run the affected scenario.
- **Missing index** → verify the hot predicate uses an index with `EXPLAIN (ANALYZE, BUFFERS)`; the
  org-led composites already exist by design (`idx_sessions_org_start`, `idx_charges_org_due`, …) — this
  pass confirms they are *used*, not just present.
- **Pool sizing / JVM caps** → re-tune Hikari max-pool and `-XX:MaxRAMPercentage` per service on the real
  RSS a run produces, not a guess.

## What is operator-run

The rig and targets are code; the **at-scale run and the environment are the operator's**:

- Running the suite against **staging** at the seeded-pool scale, and again post-cutover against prod.
- Standing up the seeded pool (platform-admin provisioning per org).
- Installing k6 on the load box (`k6` is not a build dependency).

The numbers a staging run publishes are what closes the Phase 30 load-target DoD; this document is the
rig + the yardstick, ready for that run.
