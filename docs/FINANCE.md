# Receipts & Money Reporting (BUILD_PLAN_V3 Phase 20)

Phase 19 made "who owes what" answerable. This phase finishes the money loop: a **receipt** for every
payment, and the owner's **Monday screen** — what came in, what is still owed, and who owes it. Both are
built in payment-service, in-service, with no warehouse.

## Receipts are facts, not views

A receipt is issued once and **never changes**. Two things make that true:

- **One receipt per payment** (`payment_id` unique). Issuance is idempotent — called in the
  payment-record transaction, and safe to call again on demand (a legacy payment that never got one).
  A reprint returns the identical row.
- **An immutable snapshot.** At issue time the money picture — the payment, how it was applied to
  charges, the org/branch identity — is frozen into a JSON `snapshot`. Later voids or allocations change
  the *live* balance; they never touch an issued receipt. `GET /api/receipts/{id}` deserializes exactly
  what was stored, so a reprint is byte-for-byte identical forever. (The print layer/ frontend adds
  letterhead; the backend serves the payload — no PDF rendering here.)

The snapshot carries only money facts — no discount reasons, no internal notes.

## Gap-averse numbering

The number is `{prefix}-{year}-{seq}` (e.g. `RC1-2026-000042`), where `prefix` defaults to `RC{orgId}`
so numbers are distinct across tenants. The sequence comes from a **per-org counter row**, not a
`MAX(number)+1` scan:

- The issuing transaction takes a **pessimistic row lock** on the org's `receipt_counters` row, reads
  `next`, and advances it. Concurrent issuances for one org serialize on that lock, so numbering is
  **gap-averse, monotonic, and dupe-free** under parallel recording — proven by a concurrency test that
  records N payments at once and asserts the sequences are exactly `1..N`.
- A rolled-back issuance releases the lock and the value with it, so no number is ever burned.
- `UNIQUE(org, number)` and `UNIQUE(payment_id)` are backstops; the lock is the guarantee.

The counter row is created idempotently (`INSERT … ON CONFLICT DO NOTHING`) before it is locked, so the
very first receipt of an org has no row-zero race.

> Numbering serializes payment recording per org under burst — the documented contention. It is
> acceptable because per-org counters shard naturally and desk bursts are small; Phase 30's load pass
> measures it.

## The finance aggregates (the Monday screen)

`GET /api/finance/summary?period=YYYY-MM` (default: this month), computed from the ledger at read time:

- **Collected** — money received in the period (from payments by `paid_at`), total and by branch.
- **Outstanding** — a *current* snapshot (live charges − allocations), total and by branch.
- **Aging** — outstanding split by days past due into `0-30 / 31-60 / 61+` (a not-yet-due charge folds
  into the first bucket).

`GET /api/finance/debtors?branchId=&minOutstanding=&page=&size=` — students who owe, most-owed first,
optionally scoped to a branch and a minimum balance, paginated.

Everything reconciles to the same invariant the Phase 19 property test guards
(`outstanding == charges − allocations`), so the reported numbers can never disagree with the ledger. A
**month-end suite** proves the end-to-end identities across voids and allocations: **Σ receipts == Σ
collected** (every payment has a receipt), and **outstanding == charges − allocations**, with collected
correctly period-scoped (a prior-month payment is excluded from this month's collected but still counts
in all-time Σ receipts).

## Branch attribution — the documented rule

A charge/payment is attributed to the branch **it was recorded in** — a nullable `branch_id` carried on
the row, supplied by the desk's branch context when creating a charge or recording a payment. Rows
without a branch report under the **"unassigned"** (`null`) bucket. This keeps attribution decoupled:
payment-service never has to reach into course-service for a student's enrolment branch. Attributing by
the *student's enrolment branch* instead is a later option that needs that mapping.

## Access control

| Endpoint | Who |
|---|---|
| `GET /api/finance/summary` | **OWNER / ORG_ADMIN** (the owner overview) |
| `GET /api/finance/debtors` | **STAFF and above** (the desk works the feed) |
| `POST /api/receipts` (issue) | **STAFF and above** |
| `GET /api/receipts/{id}` | the issuing side (**staff / admins**) **and the paying family** (a guardian on the student's recipient list, or the adult student) |

Branch-scoped STAFF access to the *summary* is a documented follow-up: it needs the caller's branch on
the identity, which the token does not yet carry.

## Observability

Every aggregate logs its wall-clock timing (`finance summary … (N ms)`, `finance debtors … (N ms)`) —
the index-verification signal Phase 30's load pass reads. The current implementation scans the org's
live charges per summary/debtors call; Phase 30 layers aggregate/aging indexes for large orgs.

## Out of scope (by design)

PDF rendering (a print-layer concern — the backend serves the payload), the CSV export pack (Phase 26),
and any accountant/GL integration (a rejected boundary). Receipts for historical legacy payments are
issued only on demand, honoring the Phase 19 legacy-ledger policy.
