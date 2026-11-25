# Entitlements & Usage (BUILD_PLAN_V3 Phase 18)

Phase 17 *records* what a plan allows; this phase *enforces* it — with one deliberate, narrow gate that
never touches the running of a school.

## The one gate, and where it is not

Enforcement lives at **exactly one place**: enrolling a new student in course-service. Over the plan's
active-student allowance → **422 `upgrade_required`** with the current and allowed counts, so the
product can say "you're at 120 of 120 — upgrade to add more" and route the owner to a conversation, not
an error page.

Everywhere else, nothing changes. Marking attendance, recording a payment, correcting a record, running
a session — **none of these can ever be blocked by an allowance or a control-plane outage.** A tutoring
centre must be able to run its day regardless of its billing status; the only thing a lapsed plan gates
is *growth*.

And even the growth gate never *suspends*. Over-allowance is a 422 on the next new enrollment, not a
lockout of anything that already exists. (Suspension is a separate, deliberate operator action —
Phase 17.)

## Counting: distinct students, not enrollments

Usage is **distinct active students**. A student in three courses is one student — that is the pricing
unit. So the gate fires only for a genuinely new student: enrolling someone who already has an active
enrollment elsewhere is free, because usage does not change.

course-service owns this count (it owns enrollments) and reads it directly when enforcing —
`COUNT(DISTINCT student_id)` over active enrollments. That authority is what makes the gate correct even
when the control plane is down.

## Fail-open, and why it is safe

The gate needs one thing from the control plane: the **allowance** (the band's cap). It comes from a
local `EntitlementCache`, fed by `SaasSubscriptionChanged` events — including a "birth" event emitted at
provisioning, so a new centre's cap is known from day one, not only after its first status change.

If the allowance is unknown — cache cold, organization-service unreachable — the enrollment **proceeds**.
A billing outage must never stop a centre from enrolling a student; the worst acceptable outcome is a
missed upsell. And because the *count* the gate compares against is course-service's own authoritative
data, a stale allowance can only ever make the gate too lenient for a window, never wrongly block. Fail-
open is the safe direction here by construction.

## Usage counter and reconciliation

organization-service keeps an advisory-fast usage counter for the owner's view:

- course-service emits `EnrollmentActivated` / `EnrollmentEnded` (**publish-in-path** — usage tolerates
  a lost event because reconciliation heals; the outbox stays reserved for money/entitlement *state*).
- organization-service consumes them (inbox-deduped) into a mirrored active-enrollment set and counts
  distinct students from it.
- A **nightly reconciliation** reads course-service's authoritative count and overwrites the counter,
  logging any drift. The delta should trend to zero; a persistent non-zero delta is an integrity signal,
  which is exactly why it is logged rather than silently corrected. The counter is advisory-fast;
  reconciliation is correct.

`GET /api/organization/usage` (OWNER/ORG_ADMIN) returns `{studentsUsed, studentsAllowed}`.

## Message credits

The second approved entitlement is scaffolded only: `CreditsConsumedEvent` exists as the reserved
contract so that when real SMS/email dispatch is switched on later, the event it emits is already the
agreed shape. **Nothing consumes or emits it today.**

## Completion criterion

With an allowance of 120 and 120 distinct active students, the 121st distinct student's enrollment
returns `upgrade_required` — while every daily operation, including marking attendance for all 120,
proceeds normally with the control plane offline.

## Configuration

| Property | Default | |
|---|---|---|
| `aulara.entitlement.cache-ttl-minutes` | `5` | Staleness hint for the allowance cache (never blocks) |
| `aulara.usage.reconcile-cron` | `0 45 2 * * *` | Nightly usage reconciliation |
