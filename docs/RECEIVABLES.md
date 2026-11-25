# Receivables Core (BUILD_PLAN_V3 Phase 19)

The payment ledger (Phase 12/13) records money **received**. This phase records money **owed** and joins
the two, so the desk can finally answer the question a school asks every day: *who owes what?*

Three tables carry the whole model, and one discipline governs it: **the balance is derived, never
stored.** Every number the API returns is `charges − allocations` computed at read time — it can never
drift out of sync with the rows that define it. This is the `statusFor` rule from the commercial spine,
now applied to money, where drift would be trust-ending.

## The three tables

- **`charges`** — one receivable: a registration, tuition, pack, or other item a student owes. Carries
  the gross `amount`, an optional issue-time `discount_amount` (+ internal `discount_reason`), a
  `due_date`, and the audit of a void. Its **status is not a column** — see below.
- **`payment_allocations`** — a *signed* application of one payment's money to one charge. A positive row
  applies money; a **negative row reverses** it (pointing at the row it undoes via
  `reverses_allocation_id`). Append-only: nothing is ever updated or deleted.
- **`installment_plans`** — a schedule that generates N ordinary charges at creation time. The plan is
  intent; the charges it spawns are the real obligations.

## Derived status

A charge's status is computed from its payable, the money allocated to it, and today's date
(`Charge.statusGiven`):

| Status | Meaning |
|---|---|
| `OPEN` | nothing allocated, not past due |
| `PARTIAL` | some but not all covered, not past due |
| `PAID` | fully covered |
| `OVERDUE` | past due with money still outstanding (**outranks** OPEN/PARTIAL) |
| `VOID` | cancelled by an admin (the one recorded piece of lifecycle) |

`OVERDUE` deliberately outranks `PARTIAL`, so a past-due charge surfaces on the debtors feed whatever
fraction has been paid. `VOID` is the single exception to "derived": a void is a *decision* (with a
reason and an actor), so it is a stored flag — but even then its money effect is derived, because voiding
writes reversal rows rather than mutating balances.

## The money invariants

Two conservation rules hold at every step, enforced in `AllocationService`:

1. **Never over-cover a charge** — the signed sum of a charge's allocations never exceeds its payable.
2. **Never over-draw a payment** — the signed sum drawn from a payment never exceeds its amount. The
   unapplied remainder is **credit-on-account**, visible on the balance.

A per-row `CHECK (amount <> 0)` is all the database can guard (a running sum is invisible to a row
constraint). The sums are service-guarded under two locks working together:

- the **charge** is loaded with `OPTIMISTIC_FORCE_INCREMENT`, so two allocations racing on one charge
  collide — the loser gets a **409**, never a silent double-cover;
- the **payment** is loaded with a pessimistic row lock during a manual allocation, so two allocations
  from one payment serialize instead of both passing a stale availability check.

A property test fuzzes 10 000 random `issue / pay / void / allocate` operations against a real database
and asserts all three invariants (no over-cover, no over-draw, voided charges net to zero) hold
throughout, then ties the derived balance back to the ledger: **payable == paid + outstanding**, credit
never negative.

## Recording a payment now

`record payment → auto-allocate → events`, all in one transaction. Auto-allocation walks the student's
open charges **oldest due first** and applies the payment until it runs out; any remainder stays as
credit-on-account. A payment for a student with no charges simply records with nothing to allocate — the
pre-receivables behaviour, unchanged.

An admin can also allocate manually (`POST /api/charges/{id}/allocations`) to place money on a specific
charge or spend a credit — the override path, guarded by the same invariants.

## Voids compensate, never delete

Voiding a charge (`ORG_ADMIN`+, reason required) writes a **reversal row** for each still-effective
allocation, returning that money to the paying payment as credit-on-account, then flags the charge
`voided`. The original rows remain. Nothing is destroyed; the trail always shows what happened. Voiding
an already-void charge is a 409.

## Discounts are parent-invisible

A discount is applied at issue-time (`payable = amount − discount`). Its **reason is internal** — absent
from the parent-facing balance and from the `charge.created` event, so it can never leak into a
guardian-facing message. Staff see the gross, the discount, and the reason on `/balance`; a family sees
only the net they owe.

## Installments sum exactly

A plan splits its total into N charges: each is the total floored to the cent, and the **last absorbs
the rounding remainder**, so `Σ(charges) == total` exactly — no cent created or lost by the split.
Bounded at 24 installments; generation is synchronous.

## Parent visibility

`/api/receivables/students/{id}/family-balance` is the one endpoint a family may reach. It is scoped so a
parent (a guardian on the student's recipient list) or an adult student sees **only their own**, and it
returns a strict subset: net amounts, due dates, and status — **no** gross, **no** discount, **no**
reason, **no** voided history. The full `/balance` and the debtors feed are STAFF-and-above.

## Role matrix (the strictest in the system)

| Action | Minimum role |
|---|---|
| Issue a charge / installment plan; read charges & balances; debtors feed | **STAFF** |
| Void a charge; override an allocation | **ORG_ADMIN** |
| View own family balance | the **paying family** (guardian/self) |

## Events

Issuing a charge emits **`charge.created`** on the transactional outbox (Phase 12 rails) — one event per
charge, including each installment. notification-service tells the paying family, inbox-deduped. The
payload carries the payable amount only; recording a payment still emits `payment.recorded` as before.

## Documented decision — the legacy ledger

**Payments that existed before this phase have no charge to point at.** The decision, per the plan's
"documented decision point at phase start":

> Pre-receivables payments are **historical / credit-on-account**. They are flagged `legacy = true` by
> the V6 migration and **excluded from the balance by default**, until the owner chooses a backfill
> policy. Every payment recorded through the allocation flow is `legacy = false` and participates
> normally.

Concretely, credit-on-account is computed from **non-legacy** payments only
(`nonLegacyPaidByStudent − allocatedFromStudentPayments`). This means a centre's historical cash does not
suddenly appear as a pile of unallocated credit against new charges on day one; it stays inert until a
deliberate backfill (a future, owner-chosen migration) decides whether and how to apply it. The switch is
one flag on one column — a policy the owner turns on, not a default the system imposes.

## Out of scope (deferred)

Refund-as-credit engine, scholarship workflows, family statements, receipt numbering (Phase 20), and any
general-ledger/accounting boundary (a CSV export in Phase 26, never an in-app GL). Balances and the
debtors feed here are computed in-service; Phase 20 adds receipts, per-org gap-averse numbering, and the
finance aggregates (aging buckets, per-branch) that turn the debtors list into the owner's "Monday
screen".
