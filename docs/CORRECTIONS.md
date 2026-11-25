# Attendance Corrections (BUILD_PLAN_V3 Phase 15)

Attendance gets marked wrong sometimes — the wrong student tapped, a latecomer recorded as absent.
Phase 15 makes fixing that possible **without** letting anyone quietly rewrite history or lose track of
paid-for sessions.

Three properties define the feature:

- **Append-only.** A correction never overwrites the original mark. The effective status is *derived*
  (latest correction wins), so the record always shows what was first entered and every change since.
- **Bounded.** Corrections are accepted only within a window after the session ended, measured at the
  organization's own clock.
- **Role-gated.** The teacher's post-submit lock stays. Teachers route through the existing
  change-request channel, which an admin decides.

## Endpoint

```
POST /api/sessions/{sessionId}/attendance/corrections
```

Roles: `OWNER`, `ORG_ADMIN`, `STAFF`. A `TEACHER` receives **403**.

```json
{
  "studentId": 20,
  "newStatus": "ABSENT",
  "reason": "marked the wrong student",
  "correctionId": "0b6f…-uuid"
}
```

`reason` is mandatory — a correction that cannot be explained is not auditable. It is **internal**: it
appears in the admin-facing response and the audit row, and is deliberately absent from the event, so
it cannot reach a guardian-facing notification.

`correctionId` is the client's op id. Replaying it returns the original correction rather than applying
a second one.

### Refusals

| Situation | Result |
|---|---|
| Caller is a teacher | **403** — raise a change request instead |
| Session ended more than the window ago | **409** `correction_window_closed` |
| Student already has that effective status | **409** |
| Student has no attendance record for the session | **400** |

## Effective status

Reads never show a stale mark. `GET .../attendance`, the student history, and the attendance-rate
summary all resolve the effective status — original mark, overridden by the latest correction. The
summary in particular is counted from effective statuses rather than the stored marks: a correction
that did not move the attendance rate would be invisible in exactly the number families look at.

## The pack delta (money)

session-service states the fact; **subscription-service decides what it costs**.

Only `PRESENT` consumes a session, so the delta of any correction is simply
`consumes(newStatus) − consumes(oldStatus)`:

| Correction | Delta | Effect |
|---|---|---|
| `PRESENT` → `ABSENT` / `LATE` | −1 | one session refunded |
| `ABSENT` / `LATE` → `PRESENT` | +1 | one session deducted |
| `ABSENT` ↔ `LATE` | 0 | balance untouched |

Deriving the delta rather than enumerating a matrix means the whole status table is covered by
construction. It also telescopes: correcting A→B→C costs exactly what A→C costs, so a balance depends
only on the first and effective statuses, never on how many times an admin changed their mind. Both
properties are asserted in `AttendanceCorrectionDeltaTest`.

### Refunds go back to the pack that paid

`processed_attendance` records **which subscription** a session was deducted from. A refund returns it
to *that* pack — not to "the student's current plan", which would be the wrong pack whenever the
student renewed between the original mark and the correction. Rows written before Phase 15 have no such
link and fall back to the latest plan.

### Idempotency and anomalies

The **correction id is the event id**, so the shared consumer inbox makes a replay a no-op — broker
redelivery and client retries collapse into the same mechanism. This matters more here than anywhere
else: a double-applied refund is money quietly created.

A refund with nothing consumed, or a deduction on a full pack, means the world disagrees with our
books. Those **park in the DLQ** for a human rather than being clamped — silently absorbing them would
hide a real accounting problem.

## Notification

Guardians of the corrected student receive an "Attendance updated" notice naming the new status. The
internal reason is never included.

## Configuration

| Property | Default | |
|---|---|---|
| `aulara.attendance.correction-window-days` | `7` | Days after the session ends during which it may be corrected |
