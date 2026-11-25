# Coverage: session-service (8083) — API → Frontend

**First generated:** 2026-10-03. **Updated after "fix all miss":** 2026-10-03. **Backend:** the zip (`aulara-main (5).zip`), live in Docker. `GET http://localhost:8083/v3/api-docs` returns 37 endpoints; 2 are internal (`/internal/export`, `/internal/purge`) and are skipped, leaving **35**. **"Who can call it" comes from the zip's controller and service source and was checked live through the gateway as each demo role** (matrix in §5) — not from `docs/API_PERMISSIONS.md`, which still describes my earlier Phase L backend.

**One backend edit was made for this round, with your approval:** `AttendanceService.mark` now asks the school's clock (`OrgTime.now(orgId)`) instead of the server's. Before: `LocalDateTime.now()` (UTC) was compared with session start times stored in school time (Africa/Algiers, UTC+1), so a mark was refused for the first hour of every session. See §4.1 for the before/after.

Abbreviations: **Admin** = OWNER or ORG_ADMIN (they hold every capability implicitly). **cap** = a capability. **Staff+** = OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF. Demo capabilities used for the live checks: branch manager holds MARK_ATTENDANCE, MANAGE_SESSIONS, MANAGE_SCHEDULE_TEMPLATES, DECIDE_CHANGE_REQUESTS, RUN_REPORTS (not MANAGE_ROOMS); front desk holds those plus MANAGE_ROOMS; the teacher holds none.

---

## 1. Coverage table

| Method | Path | Who can call it (zip) | `api/*.js` function | Screen(s) | Gated correctly in UI? | Status |
|---|---|---|---|---|---|---|
| GET | /api/sessions | Everyone signed in, **scoped server-side**: Staff+ all (branch-confined), teacher own, student own courses, parent children's courses. Params `scope`, `status`, `courseId`, `updatedAfter`; capped at 500 | `listSessions` (via `useSessionsBetween`, shown as the Month / Week calendar) | Timetable (staff, teacher, **student, parent**), Attendance, upcoming make-up check | yes | DONE (the current-week bug is fixed; the 500-row cap is a server limit, §4.2) |
| POST | /api/sessions | cap `MANAGE_SESSIONS` | `createSession` | Timetable → New session; **cancelled row → Schedule a make-up** | yes | DONE |
| GET | /api/sessions/{id} | Staff+ any; teacher own; student/parent only for their courses | `getSession` | Change requests; **My attendance** | n/a | DONE |
| POST | /api/sessions/{id}/cancel | cap `MANAGE_SESSIONS` | `cancelSession` | Timetable row action | yes | DONE |
| POST | /api/sessions/{id}/reschedule | cap `MANAGE_SESSIONS` | `rescheduleSession` | Timetable row action | yes | DONE |
| POST | /api/sessions/{id}/substitute | cap `MANAGE_SESSIONS` | `substituteTeacher` | Timetable row action | UI offers it to **Admin only**, narrower than the server (the picker needs the teacher list, admin-only) | DONE (admin only) |
| GET | /api/sessions/{sessionId}/attendance | Own teacher; Admin; a `MARK_ATTENDANCE` holder in their branch | `getAttendance` | Attendance → session | yes | DONE |
| PUT | /api/sessions/{sessionId}/attendance | Same set. Planned sessions only, once the session has started in **school time** (fixed, §4.1) | `markAttendance` | Attendance → Save | yes | DONE |
| POST | /api/sessions/{sessionId}/attendance/submit | Same set; optional `Idempotency-Key` | `submitAttendance` (now sends a fresh `Idempotency-Key`) | Attendance → Finalize | yes | DONE |
| POST | /api/sessions/{sessionId}/attendance/corrections | **OWNER, ORG_ADMIN, STAFF only** (branch manager refused), inside the correction window (7 days) | `correctAttendance` | Attendance → completed session → **Correct** (new status + required reason) | yes: shown for those three roles on a COMPLETED session, hidden for a branch manager; the server enforces the window and its message is shown | DONE |
| GET | /api/attendance/students/{studentId} | Staff+ any; the student; a parent for their children; teachers refused | `getStudentAttendance` | **My attendance** (student, parent) | yes | DONE |
| GET | /api/attendance/students/{studentId}/summary | Same | `getAttendanceSummary` | **My attendance** | yes | DONE |
| GET | /api/sessions/teachers/{id}/availability | Admin or that teacher | `getAvailability` | **Working hours** dialog (teacher: "My working hours"; owner/admin: any teacher) | yes | DONE |
| PUT | /api/sessions/teachers/{id}/availability | Admin or that teacher (branch manager and front desk refused) | `setAvailability` | **Working hours** dialog | yes: button only for teacher (self) and OWNER/ORG_ADMIN | DONE |
| GET | /api/sessions/teachers/load | cap `RUN_REPORTS` | `getTeacherLoad` | Reports → Teacher load | yes | DONE |
| GET | /api/sessions/stats | cap `RUN_REPORTS` | `getSessionStats` | Reports → Key figures | yes | DONE |
| GET | /api/sessions/my-stats | TEACHER only | `getMyStats` | Teacher timetable header ("N session(s) this week") | yes | DONE |
| GET | /api/sessions/audit | Admin only | `listSessionAudit` | Timetable → **History** tab (`AuditTrail`) | yes (OWNER/ORG_ADMIN only) | DONE |
| POST | /api/sessions/{sessionId}/change-requests | **TEACHER only**, own planned session | `createChangeRequest` | Teacher timetable → **Request a change** (cancel, or move with a proposed time, plus a note) | yes (teacher, planned sessions) | DONE (no substitution type, see §4.4) |
| GET | /api/change-requests | cap `DECIDE_CHANGE_REQUESTS` | `listChangeRequests` | Change requests | yes | DONE |
| POST | /api/change-requests/{id}/approve | cap `DECIDE_CHANGE_REQUESTS` | `approveChangeRequest` | Change requests | yes | DONE |
| POST | /api/change-requests/{id}/reject | cap `DECIDE_CHANGE_REQUESTS` | `rejectChangeRequest` | Change requests | yes | DONE |
| GET | /api/schedule-templates | Staff+ | `listTemplates` | Timetable → Weekly templates | yes | DONE |
| POST | /api/schedule-templates | cap `MANAGE_SCHEDULE_TEMPLATES` | `createTemplate` | Weekly templates → New | yes | DONE |
| GET | /api/schedule-templates/{id} | Staff+ | — | — | n/a | N/A (the list carries the same fields) |
| PUT | /api/schedule-templates/{id} | cap `MANAGE_SCHEDULE_TEMPLATES`; omitted `teacherId` = keep, omitted `roomId` = clear | `updateTemplate` | Weekly templates → Edit | yes | DONE |
| GET | /api/rooms | Staff+ (**teachers refused**) | `listRooms` | Structure → Rooms; Timetable pickers | yes: **the Rooms tab is now hidden from teachers** | DONE |
| POST | /api/rooms | cap `MANAGE_ROOMS` | `createRoom` | Structure → Rooms | yes | DONE |
| GET | /api/rooms/{id} | Staff+ | — | — | n/a | N/A (the list carries the same fields) |
| PUT | /api/rooms/{id} | cap `MANAGE_ROOMS` | `updateRoom` | Structure → Rooms | yes | DONE |
| GET | /api/holidays | Staff+ (**teachers refused**) | `listHolidays` | Structure → Holidays | yes: **tab hidden from teachers** | DONE |
| POST | /api/holidays | cap `MANAGE_SCHEDULE_TEMPLATES` | `createHoliday` | Structure → Holidays | yes | DONE |
| DELETE | /api/holidays/{id} | cap `MANAGE_SCHEDULE_TEMPLATES` | `deleteHoliday` | Structure → Holidays | yes | DONE |
| POST | /api/generation/trigger | cap `MANAGE_SESSIONS` | `triggerGeneration` | Timetable → Generate now | yes | DONE |
| GET | /api/generation/ledger | Staff+ (`templateId` required) | `getGenerationLedger` | Weekly templates → **Recent runs** (created / skipped holiday / blocked conflict, per date) | yes (shown wherever templates are) | DONE |

**Totals (35):** **33 DONE, 2 N/A.** No MISSING, MOCK, WRONG GATE or SHAPE MISMATCH on any endpoint. Four DONE rows are deliberately narrower than the server (substitute, the substitution request type, and the two that need the teacher list), each for a reason in §4.

**Still MOCK, not session-service:** the three dashboards (`SchoolAdminDashboard`, `TeacherDashboard`, `FamilyDashboard`). The page header's child switcher for a parent also still reads the old mock students.

---

## 2. Request/response shape check

Compared field by field with the live OpenAPI schemas, including everything added this round.

- **Sessions:** `createSession {courseId, startTime, endTime?, roomId?, makeupForSessionId?}` = `CreateSessionRequest` (`makeupForSessionId` is now sent from a cancelled row). Rows read `id, courseId, teacherId, roomId, originalTeacherId, makeupForSessionId, startTime, endTime, status, supersededBySessionId`. **`courseName` is in `SessionResponse` but the list never fills it** (§4.3), so screens make one `GET /api/courses/{id}` per distinct course shown.
- **Status enum** `PLANNED | COMPLETED | CANCELLED | RESCHEDULED`: one shared map (`SESSION_STATUS_TONE`, `sessionStatusLabels` in `utils/labels.js`) covers all four on every screen. The earlier raw "RESCHEDULED" is fixed.
- **Attendance:** `markAttendance {marks:[{studentId, status}]}` = `MarkAttendanceRequest` (optional `occurredAt` still not sent). `AttendanceView` read as `sessionStatus, totalStudents, markedCount, entries[{studentId, name, status}]`. `correctAttendance {studentId, newStatus, reason, correctionId (uuid)}` = `CorrectAttendanceRequest`. History rows `AttendanceHistoryEntry {sessionId, status, markedAt}` and `AttendanceSummary {studentId, present, absent, late, totalMarked, attendanceRate}`; `attendanceRate` is a 0–1 fraction (shown ×100). `submitAttendance` sends the optional `Idempotency-Key` header (the browser preflight passes: the gateway's CORS list allows it).
- **Availability:** `setAvailability {slots:[{dayOfWeek 1–7, startTime, endTime, branchId?}]}` = `SetAvailabilityRequest` (PUT replaces the whole list; `branchId` not offered). Responses read `dayOfWeek, startTime, endTime`.
- **Change requests:** `createChangeRequest {type, proposedStartTime?, note?}` = `CreateChangeRequestRequest`; reviewers read `ChangeRequestResponse` as before.
- **Ledger:** `GenerationLedgerResponse {id, templateId, occurrenceDate, outcome (CREATED|SKIPPED_HOLIDAY|CONFLICT), sessionId}`. **Audit:** `AuditPage {items, total, page, size}` through the shared `AuditTrail`.
- **Unchanged and matching:** templates, rooms, holidays, teacher load, session stats, generation summary.

Nothing the UI sends is unknown to the schema and nothing it reads is missing. Still unsent optionals: `occurredAt` (marks), `branchId` (availability).

---

## 3. Per role: should vs. does (after the fixes)

| Role | Should be able to do (zip, live-checked) | UI now offers |
|---|---|---|
| **OWNER / ORG_ADMIN** | Everything: sessions (list, create incl. make-up, cancel, reschedule, substitute), attendance (view, mark, submit, correct), student attendance, teacher availability, templates (+ ledger), rooms, holidays, generation, change-request review, reports, audit. | All of it, except "view any student's attendance" (no screen for an admin to open a student's history; the student and parent views exist). |
| **BRANCH_MANAGER / STAFF** (with the demo capabilities) | Sessions list/get, create, cancel, reschedule, substitute (`MANAGE_SESSIONS`); attendance view/mark/submit (`MARK_ATTENDANCE`); **STAFF only: corrections**; templates, holidays, ledger; rooms (`MANAGE_ROOMS`); change requests; reports. Not allowed: availability, audit. | All of it except substitute (needs the teacher list). **Correct** is offered to STAFF and hidden for a branch manager, matching the server. |
| **TEACHER** | Own sessions; own attendance (view, mark, submit); file change requests; set own hours; `my-stats`. Refused: rooms, holidays, templates, ledger, corrections, student history. | Own timetable with the week's session count, **Request a change**, **My working hours**, attendance. The Structure page no longer offers Rooms and Holidays. Room names are not shown (the server refuses rooms to teachers). |
| **PARENT** | Sessions of their children's courses; their children's attendance history and summary. | **Timetable** (read-only week; a chip row per child when there is more than one) and **My attendance** (one block per child: rate, present/absent/late, recent sessions). |
| **STUDENT** | Own sessions; own attendance. | **Timetable** and **My attendance** for themselves. |

**Behaviour decisions:**
- Attendance **Save** still marks every untouched student PRESENT (you chose to keep the default).
- The week view now shows Saturday and Sunday when a session falls on them (templates can repeat on any weekday).
- A cancelled session offers "Schedule a make-up" unless one is already scheduled anywhere upcoming.

---

## 4. Backend findings

1. **FIXED (your approval) — attendance blocked for the first hour.** `AttendanceService.mark` compared the session start (school time) with `LocalDateTime.now()` (server UTC). Before, three places:
   ```java
   if (LocalDateTime.now().isBefore(session.getStartTime())) { … "before the session starts" }
   if (m.occurredAt() != null && m.occurredAt().isAfter(LocalDateTime.now())) { … "in the future" }
   if (m.occurredAt() != null && m.occurredAt().isBefore(LocalDateTime.now().minusDays(replayWindowDays))) { … }
   ```
   After: `OrgTime` is injected and one `LocalDateTime now = orgTime.now(session.getOrganizationId());` feeds all three. New unit test `AttendanceMarkClockTest` (3 tests, passing) pins the clock to years the JVM clock is nowhere near. Live: a session that started 25 minutes earlier in school time accepted a teacher's mark (200); a future `occurredAt` and a session that had not started were still refused (400). session-service was rebuilt and its container recreated, nothing else restarted. **Not run:** the Testcontainers integration suite (`SessionServiceIntegrationTest`) — it needs the whole stack stopped for 10+ minutes. It builds a "now" from the JVM clock, so it is only as sensitive to a non-UTC machine as it already was for the today/upcoming scopes.
2. **`GET /api/sessions` has no date range, `past` is oldest-first, and the list is capped at 500.** Once a school has more than 500 past sessions the 500 *oldest* come back, so recent past days (last week's timetable, yesterday's attendance) are cut off. The UI now asks for the right scopes, but it cannot work around this. Needs a date-range filter or newest-first for `past`.
3. **The list never fills `courseName`** (one extra call per course in the UI).
4. **Teachers cannot read rooms or list teachers**, so a teacher sees no room name and a **substitution** request (which needs `proposedTeacherId`) cannot be offered to them. A teacher also cannot read their own requests back; the list is the reviewers' queue, so a teacher gets no status feedback.
5. **Corrections exclude BRANCH_MANAGER** (`mayCorrect` = OWNER, ORG_ADMIN, STAFF), though a branch manager can view, mark and submit. Possibly deliberate.
6. **CORRECTION to my first version of this document — teacher availability is not enforced in this deployment.** `TeacherAvailabilityService.assertWithin` returns immediately unless the server property `aulara.scheduling.enforce-availability` is on, and it defaults to **off** and is not set. I first wrote that session creation is refused outside a teacher's hours "once they have any"; that is only true when the property is on. Live: I saved Monday 08:00–12:00 for a teacher and creating a Tuesday 10:00 session for them still succeeded. So the new Working hours screen records hours correctly, and the dialog now says that sessions outside them are refused only when the school has enforcement switched on. Turning enforcement on is a configuration decision, not a code change.
7. Cosmetic: `RoomController`'s class comment says "Mutation is BRANCH_MANAGER and above", but the code requires `MANAGE_ROOMS`.

---

## 5. Live verification (through the gateway, 2026-10-03)

**Backend access matrix** (200 / 403) for the six demo roles — unchanged by this round and re-confirmed:

| Endpoint | admin | branch mgr | front desk | teacher | parent | student |
|---|---|---|---|---|---|---|
| /api/sessions | 200 | 200 | 200 | 200 | 200 | 200 |
| /api/sessions/{id} (not theirs) | 200 | 200 | 200 | 200 | 403 | 403 |
| /api/sessions/stats | 200 | 200 | 200 | 403 | 403 | 403 |
| /api/sessions/my-stats | 403 | 403 | 403 | 200 | 403 | 403 |
| /api/sessions/audit | 200 | 403 | 403 | 403 | 403 | 403 |
| /api/sessions/teachers/load | 200 | 200 | 200 | 403 | 403 | 403 |
| /api/sessions/teachers/{id}/availability | 200 | 403 | 403 | 200 (self) | 403 | 403 |
| /api/sessions/{id}/attendance | 200 | 200 | 200 | 200 | 403 | 403 |
| /api/attendance/students/{id} (+ /summary) | 200 | 200 | 200 | 403 | 403 (own child 200) | 200 (self) |
| /api/rooms, /holidays, /schedule-templates, /generation/ledger | 200 | 200 | 200 | 403 | 403 | 403 |
| /api/change-requests | 200 | 200 | 200 | 403 | 403 | 403 |

All denied writes were refused as expected (teacher, parent, student: create/cancel/reschedule/substitute, generation, template/room/holiday writes, approve/reject, corrections; parent and student: attendance PUT and submit; room and template PUTs 403 for non-holders and 404 for a holder on a missing id, so the guard runs first).

**UI, tested live in the browser pane as each role:**
- *Front desk (STAFF):* current week now shows Completed and Rescheduled sessions already held plus the Saturday and Sunday ones; "Schedule a make-up" on a cancelled row created a linked session (server `makeupForSessionId: 4`) and the row's button disappeared; Correct on a completed session (empty reason refused, then PRESENT→LATE saved and the server agreed; restored with a second correction).
- *Teacher:* own sessions only, "9 session(s) this week", Request a change (a RESCHEDULE without a time refused; a request with time and note arrived in the reviewers' queue as PENDING, then rejected); working hours dialog (invalid range refused, valid hours saved and read back); **marked three students in the first hour of a session and Save succeeded** (the backend fix); the preflight and server answer for the `Idempotency-Key` submit; Structure shows Levels, Subjects, Academic years only.
- *Parent:* Timetable with the week's real sessions (no admin controls); My attendance block for the child with the real mark (Late, rate 100%).
- *Student:* Timetable and My attendance for themselves (Present).
- *Owner/admin:* History tab lists the corrections with reasons and the substitutions; Working hours with a teacher picker saved and read back; Weekly templates → Recent runs showed all three outcomes (created, skipped holiday, blocked conflict); Structure shows all six tabs.
- **Not tested live:** a parent with more than one child (no such demo account), so the child chip row is untested; the branch-manager hiding of Correct (checked in code and the server refuses a branch manager with 403).

**Test data left behind (nothing can be deleted):** cancelled sessions 13 to 18 and one cancelled Sunday session generated by a test template; a LATE mark for one student on cancelled session 14 and marks for three students on cancelled session 17; two correction rows on session 1 (net recorded status unchanged, **but not net-neutral for the plan, see below**); change requests 3 and 4 (REJECTED); inactive templates 6, 7, 8. Working hours, the extra enrolments, the holiday and the make-up were all removed.

**Correction to the line above, found during the subscription-service check:** a correction also adjusts the student's plan (only PRESENT uses a session). My first correction, PRESENT → LATE, asked the plan for a refund; the pack had nothing consumed (that PRESENT mark had been flagged "no plan" when it was made), so subscription-service refused it and parked the message in the dead-letter queue. My second, LATE → PRESENT, was applied and used one session. So student 789's pack is now **9 of 10 sessions left instead of 10 of 10**, and one message sits in the dead-letter queue. I did not know a correction moves money-relevant counts when I ran that test, and I told you "nothing lasting changes", which was wrong. Details and the options are in `docs/COVERAGE_subscription-service.md` §4.5.

---

## 6. What is left

1. **Backend:** §4.2 (date range or newest-first `past`) and §4.4 (teachers cannot read rooms or colleagues' names) need a decision; §4.6 is a configuration choice (turn availability enforcement on or leave it recording only).
2. **Mock, not session-service:** the three dashboards and the parent header's child switcher.
3. `docs/API_PERMISSIONS.md` and `docs/COVERAGE_user-service.md` still describe the Phase L backend.

Say "next service" and I'll do subscription-service the same way.
