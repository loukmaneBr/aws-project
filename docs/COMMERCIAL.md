# Commercial Model (BUILD_PLAN_V3 Phase 17)

What Aulara charges a tutoring centre for using it. This is the phase where the platform stops being a
single-centre tool and becomes a business.

## The one rule above all others

**Two kinds of money, never confused.** A *payment* in `payment-service` is what a family pays a
centre. An *invoice* here is what a centre pays Aulara. They live in different services, different
databases, and use different words — and the events even have different prefixes (`subscription.*` for
a family's lesson pack, `saas.subscription.*` for a centre's Aulara subscription) precisely so they can
never be mistaken for each other on the wire. Confusing the two would be the worst bug this system
could ship.

## One plan, priced by size

There is a single plan (`saas_plans`, code `CORE`), versioned so a future price change is a new row
rather than an edit to billing history. It has price **bands** (`plan_bands`) by centre size — a cap
and a price, nothing more. **No code branches on a band code**; that is what keeps "one plan" from
drifting into feature tiers.

Band prices are **data**. They ship as obvious round-number placeholders (0.00) and are set with
design partners — they are meant to be filled in, not silently shipped as real pricing.

## Subscription lifecycle

`saas_subscriptions` holds one row per organization.

| Status | Meaning | How it's reached |
|---|---|---|
| `TRIALING` | Evaluating, full access | On provisioning |
| `ACTIVE` | Paid up (or granted) | Invoice paid, or operator restore |
| `PAST_DUE` | Trial lapsed / invoice unpaid | **Automatic** when a trial ends |
| `SUSPENDED` | Access blocked | **Operator only**, with a reason |
| `CANCELLED` | Left | Operator only, with a reason |

Only two transitions are automatic — a lapsed trial → `PAST_DUE`, and a paid invoice → `ACTIVE`.

**Nothing ever auto-suspends.** Suspension cuts a centre off from its own attendance and payment
records mid-term; that is a decision a person makes and signs a reason to, never a consequence of a
cron job noticing a date. Usage over a band cap never suspends either — that is Phase 18's concern, and
its answer is also not suspension. This is the conservative default the council chose (Open Decision 2).

The organization's own status mirrors the commercial one, because that mirror is what the registry
read-model already propagates to every service and what the login gate already reads. `SUSPENDED` there
blocks tenant logins; data is untouched, and un-suspending restores access instantly with nothing to
rebuild.

Status is the single output of a **pure derivation function** (`SaasSubscriptionLifecycle.statusFor`),
unit-tested exhaustively — the revenue domain's rules are readable and checkable without a database.
Every transition funnels through one method that publishes `SaasSubscriptionChanged` on the **outbox**,
exactly once: Phase 18's entitlement cache is derived from these events, so a committed transition that
never reached the broker would leave a tenant's entitlements permanently wrong.

## Trials

Provisioning a centre starts a trial of configurable length (`aulara.commercial.trial-days`, default
30). A nightly per-organization job (`TrialExpiryJob`) moves lapsed trials to `PAST_DUE`. It is
idempotent — a second run the same night finds nothing left to do — and processes each tenant in its
own transaction, so one failure never stops the sweep for the rest.

## Manual invoices

Everything about invoicing is **bookkeeping**. Aulara holds no payment credentials, charges no cards,
and moves no money. `PAID` means a platform operator confirmed a bank transfer arrived.

State machine (`DRAFT → ISSUED → PAID`, with `VOID` reachable from `DRAFT`/`ISSUED`), enforced by the
entity so no path can put an invoice into a state its history disallows:

- a **draft** can't be paid — it was never sent to anyone;
- a **paid** invoice can't be voided — a settled payment is reversed with a credit note, not an edit;
- **voiding always records a reason** — an invoice that vanished unexplained is an audit hole.

## APIs

**Platform console** (`/api/platform/organizations/{id}/...`, PLATFORM_ADMIN only, API-only by
decision): view/assign band, suspend/restore/cancel, and the full invoice lifecycle.

**Tenant surface** (`/api/organization/...`, scoped to the caller's own org from `X-Org-Id`):
- `GET/PATCH /api/organization` — the centre's name and timezone (**a timezone change is audited**; it
  moves every day-window boundary and takes effect at the next computation, not retroactively);
- `GET /api/organization/branches`, `POST`, `PUT /{id}` — branch CRUD for OWNER/ORG_ADMIN, **no count
  limit** (decision D1). This is the endpoint Scenario I had a data model for but no way to call.
- `GET /api/organization/subscription` — **OWNER only**: the owner sees their own commercial standing
  in-product; admins run the school, but the bill is the owner's business.

## What is deliberately absent

Automated card billing and webhooks (owner-gated, later), feature flags/tiers (removed by decision D1),
self-serve plan changes, and entitlement *enforcement* (Phase 18 enforces the caps this phase records).

## Migration

Org #1 — the real centre — is seeded `ACTIVE` on the plan at **zero behaviour change**: it is already
using the product and must not be trialed, invoiced, or interrupted by becoming the first commercial
tenant.
