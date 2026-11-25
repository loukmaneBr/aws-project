# Tenancy — the isolation contract

> **Status:** enforced and release-blocking as of BUILD_PLAN_V3 **Phase 10** (Quality Gate #1).
> Every service is multi-tenant; a request only ever sees data belonging to its own organization.
> This note is the contract every future contributor inherits — read it before adding an endpoint,
> a repository method, an event, or a background job.

Aulara runs many independent tutoring centers ("organizations", the tenant) on one deployment. The
entire correctness of that model rests on a single promise:

> **A caller in organization A can never observe that anything exists in organization B.**

Not read it, not mutate it, not learn of its existence. The rest of this document explains how that
promise is kept, and — just as importantly — how it is *proven* on every pull request.

---

## 1. The behavioral contract

### Wrong-org access is a 404, never a 403

When a caller references a resource that belongs to another organization, the service responds
**`404 Not Found`**, exactly as if the resource did not exist — because from that tenant's vantage it
does not. A `403 Forbidden` would *confirm the resource exists*, which is itself a cross-tenant
information leak (an IDOR oracle). So the rule is deliberate and absolute:

| Situation | Response |
|---|---|
| Resource belongs to another organization | **404** (existence not revealed) |
| Resource in my org, but I'm not allowed to touch it (e.g. not my notification) | **403** |
| Resource does not exist anywhere | **404** |

This is implemented at the data layer, not with post-hoc checks: every tenant-scoped read is an
**org-predicated query** — `findByIdAndOrganizationId(id, orgId)` — that simply returns empty for a
foreign id, which the service maps to a 404. There is no code path that loads a row and *then*
compares its org, because a forgotten comparison would be a silent leak.

---

## 2. Where the organization comes from

There is exactly one source of truth for "which tenant is this?": the **`TenantContext`**
(a `ThreadLocal<Long>` in `aulara-common`). It is populated in exactly two places:

1. **On an HTTP request** — `IdentityFilter` reads the gateway-injected `X-Org-Id` header
   (`SecurityHeaders.ORG_ID`) into `TenantContext`, and clears it when the request ends.
2. **On an event consumer** — the `@RabbitListener` sets `TenantContext` from the event envelope's
   `organizationId()` for the duration of handling, then clears it (see `NotificationEventConsumers.inOrg`
   for the canonical shape). This is why a consumer tags its writes — and resolves any downstream
   audience — within the *event's* organization, not the ambient one.

Services never read `X-Org-Id` directly. They go through the per-service **`TenantResolver`**:

```java
public long orgId() {
    Long fromContext = TenantContext.orgIdOrNull();
    return fromContext != null ? fromContext : defaultOrgId; // transitional fallback, org #1
}
```

The `defaultOrgId` fallback (`aulara.default-org-id`, default `1`) is **transitional**: it lets
headerless internal service-to-service calls and pre-tenancy code resolve to the single existing
center during the rollout. It is not a security boundary — see §5.

### The gateway is the trust boundary

`X-User-Id`, `X-User-Role`, `X-Org-Id`, and `X-Auth-Jti` are **injected by the API gateway after it
validates the JWT**, and any client-supplied copies are **stripped**. The `X-Org-Id` value is derived
from the token's `org` claim, which the gateway signed. Downstream services trust these headers
precisely because nothing external can set them — see §5 for the boundary this assumes.

---

## 3. Repository finder taxonomy

Not every finder carries `OrganizationId` in its name, and that is correct. A reviewer (and the
would-be static rule in §6) must know the three legitimate categories:

| Category | Shape | Why it's safe | Examples |
|---|---|---|---|
| **Org-predicated** | `findBy…OrganizationId…` | The tenant is in the predicate; a foreign id returns empty → 404. **Every tenant-root read is here.** | `Subscription.findByIdAndOrganizationId`, `User.findByOrganizationIdAndEmail`, `Notification.findByOrganizationIdAndRecipientUserId…` |
| **Scoped-by-parent** | `findBy<Parent>Id…` | The child is only ever reached *after* its parent aggregate was loaded org-predicated, so the org is already proven. | `Enrollment.findByCourseIdAndStatus` (course checked first), `AttendanceRecord.findBySessionId` (session checked first), `ParentStudentLink.findByParentUserId`, `RenewalRequest.existsBySubscriptionIdAndStatus` |
| **Intentionally global** | domain-key lookups with no tenant | The row is *not* tenant-owned, or the lookup is the thing that *resolves* the tenant. | Registry `OrganizationRef.findBySlug` / `Organization.findBySlug` (slug → org), inbox dedupe `existsBySessionIdAndStudentId`, the notification cross-org finders reserved for platform-admin tooling |

**Rule for new code:** a query on a **tenant-owned entity** (one with an `organization_id` column)
MUST be org-predicated *unless* it is provably scoped-by-parent. If you add a global finder, it must
fall into the third column and be obvious about it. When in doubt, predicate on the org.

---

## 4. Events carry their tenant

Every event is an envelope-v2 record whose first five components are the envelope:

```
eventId (UUID), occurredAt (Instant), organizationId (Long), correlationId (String), eventVersion (Integer)
```

`organizationId` is a **boxed `Long`** (never a primitive) so a legacy pre-envelope payload
deserializes to `null` rather than forging tenant `#0`. Producer-side constructors populate it from
`TenantContext`; consumers read it back into `TenantContext` (§2).

This is enforced structurally by `EventEnvelopeConformanceTest` (aulara-common): it reflectively
discovers **every** `DomainEvent` implementation and fails the build if any is not an immutable record
carrying the five envelope components in order. A new event that forgets the organization cannot
compile-and-pass. (The check is reflective rather than ArchUnit-based because on Java 25 the compiled
class-file version currently outruns the ASM shipped by the static-analysis libraries; the running JVM
reads its own classes natively.)

### MongoDB (notification-service)

Mongo has no Flyway, so the expand→backfill→contract runs at startup in `TenancyBackfillRunner`: it
idempotently tags any pre-tenancy document with organization #1. Bell queries use compound indexes
that **lead with `organizationId`** (`{organizationId, recipientUserId, createdAt}`), so a tenant read
is index-served and structurally cannot scan another tenant's documents.

### Background jobs

Nightly jobs (e.g. the subscription lifecycle sweep) **chunk per organization** and run each org in its
own transaction (`TransactionTemplate`), so a failure in one tenant never rolls back another and no
query spans tenants.

---

## 5. The network-trust boundary (and what is deferred)

The isolation above is enforced **at the application layer**. It assumes one thing: that only the
gateway can set `X-Org-Id`. That assumption holds at the network edge — the gateway validates the JWT,
injects the identity headers, and strips client copies — but it means a caller with **direct network
access to a service** (behind the gateway) could forge `X-Org-Id` and reach another tenant. This is
**trusted by design** at this stage: services are not exposed outside the cluster, and the gateway is
the only ingress.

Closing that last gap — defense-in-depth so the database itself refuses cross-tenant rows even on a
forged header — is **PostgreSQL Row-Level Security**, deliberately scheduled for **Phase 29 (security
hardening)**. The council's approved phasing is *app-layer proof first* (this phase), *database-enforced
isolation second*. Until then, the network boundary is the documented assumption, and the header-forgery
surface is a known, accepted, time-boxed risk — not an oversight.

**Deferred, tracked, not forgotten:**
- Postgres RLS per-tenant policies → Phase 29.
- Automated *static* enforcement of the §3 repository rule (blocked today by the Java 25 / ASM lag;
  enforced meanwhile by the behavioral pack in §6 and code review).

---

## 6. How isolation is proven on every PR

### The `tenant-isolation-pack`

Every cross-tenant test across the fleet is tagged `@Tag("tenant-isolation")` and runs as its own
CI job — **"Tenant isolation pack"** in `.github/workflows/ci.yml`:

```bash
./mvnw -B --no-transfer-progress test -Dgroups=tenant-isolation
```

The pack spans all seven domain + platform services plus the gateway and the event-envelope
conformance check:

| Service | What the tagged test proves |
|---|---|
| user | user-by-id, search, and email-uniqueness are per-org (cross-org → 404) |
| course | a course is invisible across orgs (→ 404) |
| session | a session is invisible across orgs (→ 404) |
| subscription | a subscription is invisible across orgs (→ 404) |
| payment | a payment is invisible across orgs (→ 404) |
| notification | the bell is org-scoped; cross-tenant mark-read → 404 |
| organization | a tenant token is refused by the platform provisioning API (→ 403) |
| api-gateway | platform tokens are refused on tenant routes and vice versa (→ 403) |
| aulara-common | every `DomainEvent` carries the org-bearing envelope |

Run the same command locally to reproduce it.

### Make it a required check

The pack must be a **required status check** in the repository's branch protection for `main`, so a
change that breaks isolation cannot merge even if the rest of the suite is green. This is a one-time
repository-admin setting (Settings → Branches → `main` → require "Tenant isolation pack"); it is called
out here because it lives in GitHub settings, not in code.

### Proof that the pack bites (mutation spot-check)

A gate that passes vacuously is worse than none. Whenever the pack changes, verify it still *fails* on
a real violation: temporarily weaken one org predicate (e.g. change a `findByIdAndOrganizationId` back
to `findById` in one service), run the pack, confirm that service's isolation test goes red, then
revert. The evidence for the current gate is recorded in the Phase 10 pull request.

---

## 7. Provisioning a new organization

Organizations are provisioned by a **`PLATFORM_ADMIN`** through the platform API
(`POST /api/platform/organizations`) — a tenant admin cannot, by design. Creating the organization
also creates its default branch and publishes `organization.created` / `branch.created`, which every
service consumes into its local registry read-model.

At this MVP stage an organization's **first `ORG_ADMIN` is provisioned manually** (there is no
self-service tenant onboarding yet — that arrives with the commercial-spine phases). `createUser`
always writes into the *caller's* organization, so bootstrapping the very first admin of a brand-new
org is intentionally an operator action. `scripts/seed-demo.sh` provisions a second organization as
living proof of the platform capability and documents this boundary inline.

---

## TL;DR for adding code

- **New endpoint on tenant data?** Scope the query with `TenantResolver.orgId()`; return 404 (not 403)
  for a foreign id.
- **New repository finder?** Org-predicate it, or make sure it's provably scoped-by-parent (§3).
- **New event?** It's a record; keep the five envelope fields first; the conformance test will check.
- **New consumer?** Set `TenantContext` from the envelope for the handler (§2).
- **New cross-tenant test?** Tag it `@Tag("tenant-isolation")` so it joins the pack.
