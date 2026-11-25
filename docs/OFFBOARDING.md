# Offboarding & Purge (BUILD_PLAN_V3 Phase 26 — PR-B)

The exit path: a tenant can leave, and when they do, **every trace of them is removed from every
service** — the trust guarantee schools ask for before they hand over real data. PR-B of three
(PR-A shipped the audit trail + notification TTL; PR-C brings tenant export + the entity-inventory
completeness guard + the consolidated policy doc).

## The pipeline

```
POST /api/organization/offboard              (OWNER, tenant surface)
  └─ offboard_requested_at set — recorded, audited; NOTHING destroyed, org stays live

POST /api/platform/organizations/{id}/offboard/confirm   (platform)
  └─ requires the owner's request (dual-control) → ARCHIVED + archived_at
  └─ OrganizationUpdated event → every registry marks the org ARCHIVED → logins refused instantly
  └─ data still fully intact

… retention window (aulara.offboarding.retention-days, default 90) …

purge (nightly job, or POST /api/platform/organizations/{id}/purge to expedite)
  └─ walk every domain service's DELETE /internal/purge (org-cascade, child→parent, Mongo included)
  └─ then organization_db locally, the organizations row LAST
  └─ ATTESTATION logged (not evented — nothing should consume a purge)
```

- **Dual-control.** No single actor can erase a tenant: the OWNER asks, the platform confirms. A
  confirm without an owner request is refused (409); a purge of a non-ARCHIVED org is refused (409).
- **Instant lockout, data intact.** Archiving flips the org to `ARCHIVED` and tells the registry, so
  login is refused everywhere immediately (the existing suspended/archived check) — but the retention
  window keeps the data recoverable until purge.
- **Zero residue, verifiably.** Each service's `OrgPurgeService` deletes its org rows child → parent
  (intra-service FKs honoured) via the kernel `OrgPurge` primitives, returning per-table counts.
  Purging is a per-service transaction, and the orchestrator aborts before the local delete if any
  service fails — so a purge is **never left half-done across services**; the ARCHIVED org simply
  waits for the next run.
- **Resumable.** The nightly job processes each due org in isolation; a failure logs and retries next
  sweep.

## Wiring

Each domain service exposes `DELETE /internal/purge?organizationId=` (trusted-network, not
gateway-routed). organization-service orchestrates via a load-balanced `PurgeClient` across
user / course / session / payment / subscription / notification, then purges organization_db locally
(the global `saas_plans` / `plan_bands` catalog is shared and never touched).

## Tested

Offboarding end-to-end: OWNER request → platform confirm (**ARCHIVED**, data intact) → purge → **all
six services walked** + **verified zero residue** in organization_db (a generic sweep of every
org-scoped table) + the org gone (404); plus both dual-control refusals. Domain purges are proven by
per-service zero-residue sweeps (user, payment) using the identical pattern.

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `aulara.offboarding.retention-days` | 90 | days ARCHIVED before purge |
| `aulara.offboarding.purge-cron` | `0 45 3 * * *` | nightly purge schedule |
| `aulara.clients.purge-read-timeout-ms` | 30000 | per-service purge call timeout |
