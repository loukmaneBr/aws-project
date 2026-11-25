# Write-Path Safety (BUILD_PLAN_V3 Phase 13)

The money- and attendance-bearing write paths are **idempotent**, **lost-update-safe**, and carry
**dual timestamps**. These primitives are the shared foundation for client resilience (duplicate
requests) and, later, offline replay (Phase 16). They are additive: a client that sends none of the
new inputs gets the pre-Phase-13 behaviour.

## Idempotent writes — `Idempotency-Key`

A client MAY send an `Idempotency-Key: <uuid>` header on:

| Endpoint | Effect of a replayed key |
|---|---|
| `POST /api/payments` | Returns the **first payment's** response; no second payment is recorded. |
| `POST /api/sessions/{id}/attendance/submit` | Returns the **finalized attendance view**; the session is not re-completed and no events re-fire. |

Keys are namespaced per organization — `client_operations` has `UNIQUE(organization_id, op_id)` — so
an org-B replay of an org-A key is a *fresh* operation.

**Semantics.** Check-then-claim inside the request transaction: the service first reads whether the
key already resolved (replay → return the recorded outcome), and only a first-timer inserts the claim.
The claim shares the transaction with the side effect, so a rolled-back write releases the key. A
concurrent second request that loses the claim race gets a **409** and retries. Replay returns the
operation's **outcome reference** (ids + status), not a live re-render, so a later correction (Phase 15)
cannot make a replay lie. Absent or blank key → legacy always-execute.

Aged rows are purged by a scheduled job (`ClientOperationCleanup`, default 30-day retention — past the
correction window).

## Dual timestamps — client time beside server time

- **Payments** — `paidAt` (client business date, rejected if in the future) beside `createdAt` (server).
- **Attendance** — `occurredAt` (the client's real mark time, rejected if in the future) beside
  `markedAt` (server record time). An offline mark preserves *when it was taken*, not when it synced.

## Lost-update safety — optimistic locking

`Subscription` and `Enrollment` carry `@Version`. Two writers who both read version *n* and both save
produce **one winner and one 409** (`OptimisticLockingFailureException`, mapped uniformly to 409). The
client reloads and retries — never a silent overwrite (Scenario K).

## Rejection-code vocabulary

Machine-readable reasons a client parks a rejected write under (`com.aulara.common.error.WriteRejectionCode`).
The HTTP status carries the immediate signal; the code names the specific reason within it.

| Code | HTTP | Meaning |
|---|---|---|
| `duplicate_operation` | 200/201 | Replayed key — the first outcome is returned, not re-executed. |
| `version_conflict` | 409 | Optimistic-lock conflict; reload and retry with fresh state. |
| `occurred_at_invalid` | 400 | Client timestamp is in the future or out of the accepted window. |
| `op_expired` | 409 | A queued operation is older than the window the server still accepts. |
| `session_locked` | 409 | Attendance submitted for a session no longer open to edits. |
| `roster_mismatch` | 400 | Attendance references a student not on the session roster. |
| `subscription_inactive` | 403 | The subscription is expired/inactive and cannot back the write. |

## Kernel reuse

`ClientOperationStore` / `JdbcClientOperationStore` and `ClientOperationCleanup` live in `aulara-common`
and are wired per service (`IdempotencyConfig`). Phase 19 (receivables) reuses them verbatim.
