# Audit Trail & Notification Retention (BUILD_PLAN_V3 Phase 26 — PR-A)

Phase 26 is delivered as three focused PRs. **PR-A** (this one) lands the uniform audit trail and the
notification-retention TTL. PR-B is the offboarding archive→purge pipeline; PR-C is tenant export
bundles + the entity-inventory completeness check and the full data-protection policy doc.

## The audit trail

A single kernel library gives every relational service one uniform, org-scoped, append-only trail.

- **`AuditRecorder`** (kernel) writes one row per sensitive mutation — `organization_id`, actor
  (`actor_user_id` + `actor_role`, from the request identity), `action`, `entity_type`, `entity_id`,
  a human-readable before→after `summary`, an optional `reason`, and `at` — **inside the mutating
  transaction** (a plain `JdbcTemplate` insert on the service's DataSource, the same mechanism the
  outbox/inbox use). So an audited change and its record commit or roll back together: a rolled-back
  mutation leaves no phantom line, and a committed one is never lost.
- **Explicit vs. contextual org.** Tenant ops use `record(...)` (org from `TenantContext`); platform
  ops act on an org without being *in* its tenant context, so they name the subject org directly with
  `recordFor(orgId, ...)` — and the tenant's own audit query still surfaces the change.
- **Append-only by discipline.** The application has exactly two code paths to `audit_log`: the
  recorder's `INSERT` and the query's `SELECT`. There is no update or delete path — the trail cannot
  be edited from the app.
- **`audit_log` per service** (Flyway migration), org-led index `(organization_id, at DESC)`.

### Query API

Each service exposes **`GET /api/{prefix}/audit`** (`AbstractAuditController`): OWNER/ORG_ADMIN only,
always scoped to the caller's tenant (it can never reach another org's rows), optional narrowing by
`entity`/`entityId`, newest-first, paginated. **No cross-service aggregator** — each service answers
for its own trail (the simplicity rule). The routes:

| Service | Route | Audited actions (PR-A) |
|---|---|---|
| user-service | `/api/users/audit` | `user.created`, `user.deactivated`, `user.reactivated` |
| payment-service | `/api/finance/audit` | `charge.voided` (the void + its allocation reversals) |
| session-service | `/api/sessions/audit` | `attendance.corrected` (Phase 15's trail generalized in), `session.substituted` |
| organization-service | `/api/organization/audit` | `organization.status_changed`, `invoice.voided` |

Phase 15's correction trail is **dual-written** into the uniform table this release, per the plan's
"data migrated or dual-written one release" note; the dedicated `attendance_corrections` table stays
as-is for now.

## Notification retention (the unbounded-growth fix)

A MongoDB **TTL index** on `notifications.createdAt` (`ttl_notifications_created_at`) lets the bell
collection self-prune: Mongo deletes a document once it is older than the horizon —
`aulara.notifications.retention-days`, default **548 (18 months)**. Ensured idempotently at startup;
a horizon *change* conflicts with the existing index and is logged for a manual rebuild rather than
failing boot.

## Wiring

Each relational service wires the recorder + query on its own DataSource with a tiny `AuditConfig`
(the deterministic per-service pattern the inbox/outbox use). Mongo-only notification-service has no
relational trail — its retention is the TTL index above.

## Tested

Voiding a charge is audited and the trail is **role-gated (teacher → 403)** and **org-scoped** (another
org sees nothing) — the comprehensive proof of the mechanism, plus the substitution trail and the TTL
index. The remaining adopted sites use the identical recorder/query/controller and their per-service
suites cover them on CI.

## Deferred to PR-B / PR-C

The offboarding pipeline (soft-delete → ARCHIVED instant lockout → retention → purge to zero residue,
with attestation), per-tenant export bundles, the ArchUnit entity-inventory completeness guard, and
the consolidated data-protection/retention policy document.
