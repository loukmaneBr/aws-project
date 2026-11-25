# Offline Sync Contract (BUILD_PLAN_V3 Phase 16)

Aulara has **no sync service**. Offline capability is a *contract property* of ordinary endpoints: the
server offers incremental reads and idempotent writes, and the client assembles them into a sync
engine. This document is that contract — the backend half is implemented; the client engine is built
with the UI.

The design rests on three primitives already in place: **op-ids** make replayed writes safe (Phase 13),
**refresh tokens** make reconnect re-auth possible (Phase 14), and **corrections** give late edits a
legitimate path (Phase 15).

## Streams

A *stream* is a set of rows a client keeps a checkpoint for. Every row carries `updatedAt` — a
**server-clock** timestamp — and every stream accepts `updatedAfter`.

| Stream | Endpoint | Notes |
|---|---|---|
| Sessions | `GET /api/sessions?scope=today\|upcoming&updatedAfter=…` | Role-scoped as usual |
| Attendance | `GET /api/attendance/students/{id}?updatedAfter=…` | A correction touches its record's `updatedAt`, so amended marks appear here |
| Roster | `GET /api/courses/{id}/roster?updatedAfter=…` | |
| Subscriptions | `GET /api/subscriptions?updatedAfter=…` | |
| Payments | `GET /api/payments?updatedAfter=…` | |
| Bell | `GET /api/notifications?updatedAfter=…` | Includes rows that became *read* — a delta reports changes, so it ignores `unread` |

The per-session attendance **view** (`GET /api/sessions/{id}/attendance`) is deliberately *not*
delta-filtered: it returns a roster plus marks, and filtering its entries would silently drop the
unmarked students that make it a roster. Sync the session stream, then re-fetch the view for sessions
that changed.

**There are no tombstones, and none are needed.** Nothing is hard-deleted by design — archival,
withdrawal and cancellation are status changes, which arrive as ordinary updates.

## Checkpoints

1. Per stream, the client stores `max(updatedAt)` across the rows it has accepted.
2. It refetches with `updatedAfter = checkpoint − ε` (a few seconds). Re-receiving a row is harmless —
   rows are replaced by identity — whereas *missing* one is not, and a small overlap costs nothing.
3. **Checkpoints use server timestamps only.** Never send a device clock as `updatedAfter`: a phone
   running two minutes fast would skip every row written in those two minutes, permanently.

The reciprocal rule: **client clocks describe facts, server clocks order changes.** `occurredAt` (when
attendance was actually taken) is client-supplied and preserved as history; `updatedAt` is server-set
and is the only thing checkpoints compare.

Delta reads are ordered **oldest-change-first** and paginated, so a client can walk pages and advance
its checkpoint as it goes. Page caps still apply — a delta read is not a bulk export.

## Replay

Queued writes replay through the **ordinary endpoints**, each carrying its `Idempotency-Key`
(Phase 13). There is no batch endpoint: per-operation replay was chosen so one bad operation cannot
poison a batch.

**Ordering.** Per entity, replay in the order the operations were made:

- attendance marks **before** their submit, and a submit **before** any correction of it;
- payments are independent of attendance and may replay in any order relative to it.

**Partial failure.** Continue past a rejection — do not stop the queue. Park the rejected operation
under its code and carry on; one refused mark must not block the afternoon's payments.

**Rejection codes** (in the error body's `code` field):

| Code | Meaning | Client action |
|---|---|---|
| `op_expired` | The operation is older than the correction window | Park for staff review — a human decides |
| `session_locked` | The session is closed to further edits | Park; staff may correct it |
| `version_conflict` | Someone else changed the row first | Refetch and re-apply |
| `occurred_at_invalid` | Client timestamp is in the future or out of range | Drop; the device clock is wrong |
| `duplicate_operation` | Already applied | Success — the first outcome stands |

## Long-offline policy

Attendance is **time-bounded**: a queued mark whose `occurredAt` is older than the correction window
(7 days, `aulara.attendance.correction-window-days`) is refused with `op_expired`. Past that point the
system will not rewrite the past silently — staff decide. This is the *same* boundary corrections
respect, so the two paths cannot disagree.

Payments are **not** time-bounded: they are append-only records of something that really happened, and
`paidAt` preserves when. A payment queued during a long outage is accepted whenever it arrives.

## Convergence

After replaying, the client refetches every stream with its checkpoints. **The server is the
authority**: whatever it returns replaces local state.

This converges because each piece is deterministic on its own — replayed writes are idempotent by
op-id, concurrent edits to the same row are settled by optimistic locking (one winner, one 409), and
an attendance value amended after the fact is settled by the correction rule (latest correction wins).
So an "offline afternoon" of queued marks and payments, replayed against a server that also saw online
edits, lands on one defined final state with no manual repair.

## Client storage obligations

The device is the weakest link in this design, so the client must:

- **encrypt** the local store;
- hold **only the daily working set** — today's sessions, their rosters, the queue — never the archive;
- **expire** cached data on sign-out, on token-family revocation, and after a bounded idle period;
- keep the queue **durable but bounded**, surfacing parked operations to the user rather than retrying
  them silently forever.
