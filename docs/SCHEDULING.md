# Rooms, Holidays & Conflict Detection (BUILD_PLAN_V3 Phase 21)

The scheduling lane gives session-service the physical-world model a school expects: **rooms**, a **holiday
calendar**, and **conflict detection** that makes double-booking a teacher or a room impossible. It is
independent of the commercial spine, and it is the groundwork the session generator (Phase 22) stands on.

## Rooms

A **room** belongs to exactly one branch; its name is unique within that branch. `branch_id` is a logical
reference to the branch read-model (validated in-service — branches arrive by event, so no hard FK). An
inactive room stays in the data and in history but is not offered for new bookings.

- Mutation: **BRANCH_MANAGER and above**; reads: **STAFF and above**. (Confining a BRANCH_MANAGER to their
  own branch is a documented follow-up — it needs the caller's branch on the identity, which the token
  does not yet carry.)
- `POST/GET/PUT /api/rooms` — create, list (optionally by branch), update name/active.

## Holidays

Org-level by council decision (no per-branch holidays). One row per date (`UNIQUE(org, date)`).

- Mutation: **ORG_ADMIN and above**; reads: **STAFF and above**.
- `POST/GET/DELETE /api/holidays`.
- `HolidayService.isHoliday(org, date)` is exposed for the Phase 22 generator, which skips these dates
  when materializing sessions.

## Sessions gain a room

A session may name an optional **room**, validated to be **active and in the session's branch** (a room on
a branchless, org-wide session is rejected — a room is a branch fixture). On reschedule the replacement
keeps the original room unless a new one is named.

## Conflict detection

The same **teacher**, or the same **room**, cannot occupy two overlapping intervals within an organization.
Applied on **both** mutation paths — session create and reschedule.

- **Overlap is strict**: `start < other.end AND other.start < end`. Back-to-back sessions that merely
  **touch** endpoints (one ends exactly as the next begins) do **not** conflict.
- **Org-zone math**: sessions store the organization's own local datetimes (Phase 07), so comparing them
  directly *is* the org-zone interval math — no cross-zone conversion within one org.
- **Excluded from the conflict set**: a **cancelled** or **superseded** (rescheduled) session frees its
  slot; and an **already-ended** session no longer holds its teacher or room (a future booking can never
  overlap a past interval anyway, so this only ever matters to a past-dated backfill). "Ended" is measured
  at the organization's clock.
- **Self-exclusion**: a reschedule excludes the row being superseded, so a session never conflicts with its
  own replacement.

### The actionable 409

A refused booking returns **409** with a payload that **names the blocker**, so the desk can point the user
straight at it rather than showing a bare "conflict":

```json
{
  "status": 409,
  "code": "schedule_conflict",
  "message": "Teacher 10 is already booked by session 42 from 2026-09-01T14:00 to 2026-09-01T15:00",
  "resource": "TEACHER",
  "resourceId": 10,
  "conflictingSessionId": 42,
  "conflictStart": "2026-09-01T14:00:00",
  "conflictEnd": "2026-09-01T15:00:00"
}
```

`resource` is `TEACHER` or `ROOM`. Each rejection is logged (`schedule conflict: org=… teacher=… blocked
by session …`) — the scheduling-pressure signal the council asked for.

## Indexes

The overlap predicate scans a teacher's or a room's sessions in a time window, so two org-led indexes keep
that a range scan, not a table scan: `(organization_id, teacher_id, start_time)` and
`(organization_id, room_id, start_time)`. Phase 30 verifies them under load.

## Out of scope (by design)

Room *capacity* planning, cross-branch room sharing, per-branch holidays, and availability preferences —
all deferred as over-modeling for the MVP.

---

# Schedule Templates & The Generator (Phase 22)

The council's **anti-RRULE** recurrence (ADR-007). Instead of storing recurrence rules and computing
occurrences on every read, a **weekly template materializes ordinary `Session` rows** N weeks ahead. A
term's timetable stops being hundreds of hand-made sessions — and every generated session is
**indistinguishable from a manual one** downstream (attendance, packs, events, notifications all run
unchanged, because it is just an ordinary row).

## Templates

`ScheduleTemplate` = org + course + weekday + start time + duration + optional room + active window
(`active_from` / `active_until`) + active flag. Teacher and branch default from the course; the teacher
is overridable, the room optional (validated into the course's branch, as for a manual session). Mutation
is ORG_ADMIN/BRANCH_MANAGER; reads STAFF+. Endpoints under `/api/schedule-templates`.

## The generator

For each org, in the org's own timezone, over a configurable horizon
(`aulara.generation.horizon-days`, default 21 — the plan's 2–4 weeks):

1. Compute each active template's occurrence dates (weekday × horizon, clamped to the active window).
2. For each occurrence, in **its own transaction**, decide and record on the **generation ledger**:
   - already decided (a ledger row exists) → **skip** — this is what makes re-runs idempotent;
   - the date is an org holiday → `SKIPPED_HOLIDAY`, no session;
   - a teacher/room conflict (reusing Phase 21) → `CONFLICT`, no session — **surfaced, never silent**;
   - otherwise → create an ordinary `Session`, emit the ordinary `SessionCreated` event, record `CREATED`.

**Idempotency is the ledger's `UNIQUE(template_id, occurrence_date)`**, not a scan of the sessions table.
Two overlapping runs cannot double-materialize: the second's ledger insert loses the race and its whole
transaction rolls back (the session is undone, no phantom event escapes — the ledger row is written
before the event is published). A double-run over the same horizon produces identical results.

Runs are **isolated**: one org's chunk failing (or one occurrence racing) never blocks the rest, and each
run logs a per-org summary — `created / skipped-holiday / conflict` — the ops view of scheduling health.

Triggers: the nightly `@Scheduled` job (`GenerationJob`) runs every org; `POST /api/generation/trigger`
(ORG_ADMIN) runs one org now, for "we just added Wednesday classes" immediacy. `GET
/api/generation/ledger?templateId=` shows what a run did.

## Future-only edits

Editing a template reconciles **only future, unmarked** occurrences: a still-`PLANNED` generated session
for a future date is superseded (cancelled) and re-materialized under the new template. **Past occurrences
and attendance-bearing sessions (anything no longer `PLANNED`) are left exactly as they are.** Manual
one-off session creation is never affected by templates — "never a cage."

## The ADR-007 payoff

A generated session is an ordinary `Session` row. It flows through attendance, pack deduction, events, and
notifications with **no special-casing anywhere** — the same code a manual session uses. That
indistinguishability is the whole point: recurrence is a *materialization* concern, not a downstream one.

---

# Substitutions & Make-Up Links (Phase 23)

The two operational gaps the councils named, finishing the scheduling lane. Both ride on the 21–22 model.

## Teacher substitution

`POST /api/sessions/{id}/substitute` (ORG_ADMIN/BRANCH_MANAGER) swaps the teacher for **one** session:

- **PLANNED-only**, and **conflict-checked** — the substitute must be free at that interval (reusing
  Phase 21; a clash returns the same actionable `schedule_conflict` 409 naming the blocker).
- The **effective `teacherId` becomes the substitute**, so attendance ownership, conflict checks, and
  listings all follow whoever is actually teaching — while `originalTeacherId` preserves the first
  original for audit and `substituteTeacherId` records the current stand-in.
- A **`TeacherSubstituted`** event fans out to the roster's students/guardians and **both** teachers
  (stepping out and stepping in); notification-service delivers the notices, inbox-deduped.

## Make-up links

Session creation accepts `makeupForSessionId`, which **must reference a CANCELLED session in the same
org** (the org scoping is the cross-tenant guard — a foreign id reads as "unknown"). The link is visible
in session reads, so a parent can see that a cancelled class has a make-up, much like the supersede chain.

## Substitution as a change request

The teacher change-request machinery gains a `SUBSTITUTION` type: the session's own teacher proposes a
substitute (`proposedTeacherId`), and an admin's approval **executes the substitution through the exact
same operation** an admin would call directly — one approved request does the whole thing, events and all.
Reuse, not reinvention.


