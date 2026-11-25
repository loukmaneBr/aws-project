# Production cutover — org #1 (BUILD_PLAN_V3 Phase 30)

The plan's **last migration**: the real centre's data path moves from the dev host to production. This is
an **operator procedure** (credentialed, single-threaded, irreversible past the point of no return). It is
written to be executed step-by-step; every gate must pass before the next step.

> **Do not start** until the [preconditions](#preconditions) are all green. The dry run for this is the
> Phase 28 restore rehearsal ([BACKUPS.md](BACKUPS.md)) — if that has never passed, stop here.

## Preconditions

- [ ] Production environment live and **empty-smoke-green**: prod stack deployed
      ([DEPLOYMENT.md](DEPLOYMENT.md)), DNS + TLS on the real domain, SOPS secrets populated
      ([SECRETS.md](SECRETS.md)), alerts live ([RUNBOOK.md](RUNBOOK.md)), `scripts/smoke.sh` passes
      against empty prod.
- [ ] **Restore rehearsal passed** within the last quarter (RTO ≤ 4 h proven) — [BACKUPS.md](BACKUPS.md).
- [ ] Managed Postgres **PITR enabled** on prod (RPO ≤ 15 min).
- [ ] Email deliverability DNS (SPF/DKIM/DMARC) live and a test send verified ([EMAIL.md](EMAIL.md)).
- [ ] RLS soaked **on** in staging with the tenant-isolation pack green ([SECURITY.md](SECURITY.md)).
- [ ] Rollback rehearsed (`rollback.yml`, < 10 min) and the **dev host kept warm** (do not decommission).
- [ ] Cutover window scheduled at a genuine quiet hour (the centre's timezone, outside class + desk hours).

## The cutover

Per-service databases move together; the org is one logical dataset spread across the service DBs
(`user_db`, `course_db`, `session_db`, `payment_db`, `subscription_db`, `organization_db`) plus Mongo
(`notification_db`). Keep them consistent by freezing writes for the window.

### T-minus (prepare)
1. **Announce** the maintenance window; put the dev host in **read-only / maintenance** (stop the write
   surfaces, or accept and measure a short delta window — the centre is single-desk, so a clean freeze is
   simplest).
2. **Baseline counts** on the dev host: `./scripts/restore-verify.sh > /tmp/cutover-before.txt`.

### T-zero (move)
3. **Dump** each Postgres service DB from the dev host and the Mongo archive (the same shapes
   `scripts/backup.sh` produces). Capture the exact freeze timestamp.
4. **Restore** into production: load each dump into its prod managed-PG database; Mongo via
   `mongorestore --archive --drop` ([BACKUPS.md](BACKUPS.md) step 4). Flyway does **not** re-run data —
   the schema is already migrated on prod; you are loading rows.
5. **Enable RLS** on prod: flip `aulara.rls.enabled=true` per service (staging-soaked). Confirm the app
   role is **non-superuser** first ([SECURITY.md](SECURITY.md) — a superuser silently bypasses RLS).

### T-plus (verify — every gate must pass)
6. **Count sweep:** `./scripts/restore-verify.sh > /tmp/cutover-after.txt` on prod, then
   `diff /tmp/cutover-before.txt /tmp/cutover-after.txt` → **must be empty**. A non-empty diff is a
   **no-go**: roll back (below).
7. **Smoke:** `BASE_URL=https://<domain> SMOKE_EMAIL=<admin> SMOKE_PASSWORD=<pw> ./scripts/smoke.sh` →
   PASS (health → login → one write).
8. **One journey per role** on prod: an owner reads finance; a teacher opens today's schedule + submits
   attendance; a parent sees their child; a platform-admin lists orgs and is refused a tenant route.
9. **Flip traffic:** point the real domain/clients at prod. The dev host stays warm (rollback window).

### Point of no return
Once the centre transacts new business (a payment, an attendance submit) on prod, prod is authoritative.
Before that line, rollback is clean; after it, rollback means reconciling the delta by hand — so hold the
line until steps 6–8 are all green.

## Rollback window

Defined and time-boxed (e.g. the first 24 h): if a blocking defect appears **before** the point of no
return, re-point clients back at the still-warm dev host and re-open its write surfaces — no data moved
that prod uniquely holds. After the point of no return, rollback is a **forward-fix + manual reconciliation
of the delta**, not a re-point; escalate rather than improvise.

## Post-cutover

- [ ] **Re-verify PITR** on prod (take a test restore point) — [BACKUPS.md](BACKUPS.md).
- [ ] Watch the SLO dashboard for a **full operating day** — the phase completion criterion is the centre
      running a full day in production within SLO ([PRODUCTION_READINESS.md](PRODUCTION_READINESS.md)).
- [ ] Decommission the dev host **only after** the rollback window closes and the day-in-prod is clean.
- [ ] Attest the cutover in the ops log (date, operator, elapsed, count-sweep result, smoke result).

Mark the cutover complete in [PRODUCTION_READINESS.md](PRODUCTION_READINESS.md) and record the go-live date.
