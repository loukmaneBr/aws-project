# Data Protection (BUILD_PLAN_V3 Phase 26 — PR-C + consolidated policy)

The trust a tutoring centre needs before it hands over real data about real children: we can say who
touched what, we don't keep what we no longer need, we can give it all back, and we can erase every
trace on request. Phase 26 lands those four guarantees across three focused PRs. This document is
**PR-C** — tenant **export / portability** and the **completeness guard** — and the umbrella policy
that ties all four together.

| Guarantee | Mechanism | PR | Doc |
|---|---|---|---|
| **Accountability** — who did what | uniform org-scoped append-only audit trail | PR-A | [AUDIT.md](AUDIT.md) |
| **Retention** — don't keep the transient | Mongo TTL on notifications (~18 months) | PR-A | [AUDIT.md](AUDIT.md) |
| **Erasure** — the right to leave | offboarding archive → purge, verified zero-residue | PR-B | [OFFBOARDING.md](OFFBOARDING.md) |
| **Portability** — the right to take it out | complete cross-service export bundle | PR-C | this doc |

The two hardest guarantees — erasure and portability — are held to the same standard by design: **what
we can hand over is exactly what we can delete.** Export and purge walk the same set of services and the
same set of tenant tables, and one guard proves neither can silently miss a tenant entity.

## Export / portability

The OWNER can pull their organization's entire footprint as one bundle.

```
POST /api/organization/export        (OWNER only, tenant surface, gateway-routed)
  └─ ExportService assembles:
       organization-service   — read locally
       user / course / session / payment / subscription / notification
                              — GET {service}/internal/export?organizationId={id}
  └─ audit: organization.exported (row + service counts)
  └─ 200 → the bundle
```

- **OWNER-only.** A centre's admins run the school; taking out the *whole* tenant's data is the
  owner's prerogative, not an operator's (`CurrentUserContext.requireOwner()`). Scoped to the caller's
  own org from the gateway-injected `X-Org-Id` — there is no path here that names another tenant.
- **Same footprint as purge.** `ExportService` walks the identical service list as the offboarding
  purge (`OffboardingService`), deliberately kept in lock-step. A single service failing aborts the
  whole export — a partial bundle is never returned as if it were complete.
- **Audited.** Every export writes one `organization.exported` audit row (with the row/service totals),
  so pulling a full copy of a tenant's data is itself accountable.

### The bundle

```jsonc
{
  "manifest": {
    "schema": "aulara.org-export.v1",
    "organizationId": 42,
    "generatedAt": "2026-08-12T15:37:00Z",
    "services": ["organization-service", "user-service", … , "notification-service"],
    "totalRows": 1234
  },
  "data": {
    "organization-service": { "organizations": [ … ], "branches": [ … ], … },
    "user-service":         { "users": [ … ], "student_profiles": [ … ], … },
    …
    "notification-service": { "notifications": [ … ], "notification_preferences": [ … ], … }
  }
}
```

Every family is a list of JSON-ready `column → value` rows. Relational services read each family with
`SELECT * FROM {table} WHERE {org column} = ?` (kernel `OrgExport`, org predicate always bound — scoped
by construction); notification-service reads the equivalent Mongo documents. `generation_ledger`,
`audit_log`, and the like are included because they are the tenant's own record; the outbox/inbox
plumbing and the shared SaaS catalog (`saas_plans`, `plan_bands`) are not — they are neither the
tenant's data nor tenant-scoped.

### Per-service families

Each service declares the families it owns as `OrgExportService.FAMILIES` (family name → `table` or
`table:column`, column defaulting to `organization_id`):

| Service | Families exported |
|---|---|
| organization-service | organizations *(by id)*, branches, saas_subscriptions, invoices, org_active_enrollments, org_usage, signup_verification_tokens, audit_log |
| user-service | users, student_profiles, teacher_profiles, parent_student_links, user_branches, refresh_tokens, password_reset_tokens, branches_ref, audit_log |
| course-service | courses, enrollments, branch_refs |
| session-service | sessions, attendance_records, attendance_corrections, session_change_requests, schedule_templates, generation_ledger, rooms, org_holidays, branch_refs, audit_log |
| payment-service | charges, payments, payment_allocations, installment_plans, receipts, receipt_counters, audit_log |
| subscription-service | subscriptions, renewal_requests, processed_attendance |
| notification-service *(Mongo)* | notifications, notification_preferences, organizations_ref |

The `/internal/export` endpoints live under `/internal/**` — **not** gateway-routed, reachable only
inside the trusted cluster, resolved service-to-service by name over a `@LoadBalanced` client (same
transport as the purge endpoints).

## The completeness guard

The risk with a hand-maintained family list is silent drift: someone adds a tenant entity in a later
phase and forgets to export (or purge) it. The guard makes that a **build failure**, not a data-
protection gap.

- **`TenantEntities`** (kernel) scans a service's package for JPA `@Entity` classes that carry an
  `organizationId` field — i.e. rows a tenant owns — and returns their `@Table` names. Annotations are
  matched by name, so the kernel needs no `jakarta.persistence` dependency.
- **`OrgExportCompletenessTest`** (one per relational service) asserts
  `TenantEntities.tenantTables("com.aulara.{svc}") ⊆ FAMILIES tables`. Add a new org-scoped entity
  without wiring it into export and the test turns red, naming exactly the missed table.

Because export and purge share the footprint, the guard protects both: a tenant table that would be
missed by export is the same one that would be left behind by purge. Purge is additionally proven at
runtime by the zero-residue sweep (see [OFFBOARDING.md](OFFBOARDING.md)), which counts every
`organization_id`-bearing table in each service's DB back to zero.

**Boundaries of the guard** (deliberate, for the lightweight variant):

- It covers entities scoped **directly** by an `organizationId` field. FK-children scoped only through a
  parent (e.g. `payment_allocations`) are listed in `FAMILIES` by hand — the guard does not require
  them, but purge's runtime zero-residue sweep still catches any residue.
- notification-service is document-based (Mongo `@Document`, not JPA `@Entity`); its families are
  hand-listed and covered by the export e2e rather than the entity scanner.

## Erasure — offboarding

Full detail in [OFFBOARDING.md](OFFBOARDING.md). In short: OWNER requests → platform confirms
(dual-control, no single actor can erase a tenant) → `ARCHIVED` (instant lockout, data intact) →
retention window → purge across every service, org row last, with attestation. Verified to zero
residue by an `information_schema` count sweep.

## Accountability & retention

Full detail in [AUDIT.md](AUDIT.md). Every sensitive mutation writes one append-only, org-scoped
`audit_log` row **inside the mutating transaction**, queryable by admins over an org-scoped API.
Transient notifications self-expire via a Mongo TTL index, so we don't retain what we no longer need.

## What a school is promised

1. **We can tell you who touched a record, and when** — the audit trail.
2. **We don't hoard your transient data** — retention TTL.
3. **You can take everything out, yourself, any time** — the export bundle.
4. **You can make us forget you entirely** — offboarding purge to verified zero residue.

Guarantees 3 and 4 are held to one footprint and proven by one guard, so the promise "we can give it
all back" and the promise "we can erase all of it" can never quietly diverge.
