# Dashboards: where every figure comes from (Phase 4, 2026-10-09)

Every figure is read from the backend, one independent request per figure, so a failure in one never blanks the others. While a request is loading the card is a placeholder; if it fails the card shows a dash and "Could not load · Try again". **A zero is only ever what the server (or a calculation on what it sent) really said.** Nothing comes from the sample database any more (`useCollection`, `data/mock`) on any dashboard.

## The scope rule (school-management dashboard)

The backend's statistics endpoints cover the **whole school**: `GET /api/users/stats`, `/api/subscriptions/stats`, `/api/sessions/stats`, `/api/payments/summary`, `/api/finance/summary`, `GET /api/change-requests`, `/api/finance/debtors` are **not** confined to a person's branches (verified in the services). Only the class list (`GET /api/classes`) and the session list (`GET /api/sessions`) are confined (`outOfBranchScope`). So:

- someone limited to branches (`user.branchIds` not empty) is **never** asked for, or shown, a school-wide figure; they get the confined sources;
- someone with the whole school gets the statistics they hold the capability for (OWNER and ORG_ADMIN hold all implicitly);
- a figure the person may not read is **not requested** (no 403s are provoked to fill a card).

## School-management dashboard (OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF) — `pages/dashboard/SchoolAdminDashboard.jsx`

| Card / component | Backend endpoint | Who gets it | Status |
|---|---|---|---|
| Students (value) | `GET /api/users/stats` → `activeStudents` (caption: `countsByRole.STUDENT` "on record") | whole-school + `RUN_REPORTS` | done |
| Students (branch-scoped, or no `RUN_REPORTS`) | sum of `enrolled` over the active classes of the current year (`GET /api/classes?academicYearId=`) — caption "placed in classes" | everyone | done |
| Teachers | `GET /api/users/stats` → `countsByRole.TEACHER` | whole-school + `RUN_REPORTS` | done (card hidden otherwise) |
| Classes (+ levels) | `GET /api/academic-years/current` (404 = no active year), `GET /api/classes?academicYearId=`, `GET /api/levels` | everyone (classes confined to branches by the server) | done |
| Sessions today | `GET /api/sessions?scope=today` (+ `upcoming` for the chart), counted in the browser by date; caption = cancelled count | everyone (confined to branches) | done |
| Active plans / Plans expiring soon | `GET /api/subscriptions/stats` → `activeCount`, `expiringSoonCount` | whole-school + `RUN_REPORTS` | done |
| Change requests | `GET /api/sessions/stats` → `pendingChangeRequests`; without `RUN_REPORTS`: `GET /api/change-requests?status=PENDING` (length) | whole-school + `RUN_REPORTS` / `DECIDE_CHANGE_REQUESTS` | done |
| "Sessions, next 14 days" chart | `GET /api/sessions` (today + upcoming), PLANNED sessions per day | everyone | done |
| "Students by level" donut | classes (`levelId`, `enrolled`) + `GET /api/levels` | everyone | done |
| Recent activity | audit trails: `GET /api/users/audit`, `/api/academic/audit`, `/api/sessions/audit`, `/api/organization/audit` (5 each, merged, newest 7; the server's own `summary` text) | OWNER, ORG_ADMIN only | done |
| Fees collected (owner/admin) | `GET /api/finance/summary` → `collected`, `outstanding`, `aging` (over 30 days = `days31to60` + `days61plus`), `currency` | OWNER, ORG_ADMIN | done |
| Fees collected (staff) | `GET /api/payments/summary` → `totalCollected`, `paymentCount`; currency from a charge | whole-school + `VIEW_FINANCE` | done |
| Quick actions, header buttons | role/capability checks through `utils/permissions.js` | per role | done |

**No backend source (not shown, not invented):**
- **School-wide attendance rate and its 14-day trend** — the backend only has a per-student summary (`GET /api/attendance/students/{id}/summary`) and per-session attendance; no school-wide aggregate. (The old attendance card became "Sessions today"; the trend chart became the sessions chart.)
- **"New students in the last 30 days"** — user records expose no creation date to this role.
- **"Teachers on leave"** — the backend has no such status (users are ACTIVE or INACTIVE).
- **Fees "billed" total and a progress bar** — the finance summary has collected / outstanding / aging, no billed-in-period figure.
- **Grades, assignments, "View grades"** — no grades or assignments endpoint exists in any service (see below).

## Teacher dashboard — `pages/dashboard/TeacherDashboard.jsx`

| Card / component | Backend endpoint | Notes |
|---|---|---|
| My classes | `GET /api/courses?mine=true` (count; class subjects and standalone courses, as on My classes) | server-scoped to the teacher |
| My students | `GET /api/courses/{id}/roster` for each of those courses; distinct `studentId`s | a course's own teacher may read its roster |
| Lessons today | `GET /api/sessions` (scopes `past`/`today`/`upcoming`, own sessions only), PLANNED + COMPLETED of today | a cancelled or moved session is not a lesson |
| Sessions this week | `GET /api/sessions/my-stats` → `sessionsThisWeek` (the server's count, all statuses) | teacher-only endpoint |
| Today's schedule / Next lessons | the same sessions; if none today, the next day that has lessons; course names via `GET /api/courses/{id}` | |
| "Your lessons this week" chart, "Upcoming lessons" | the same sessions | |
| ~~Class averages, open assignments, due-soon assignments~~ | **none** — no grades/assignments backend | replaced by the real chart/list above |

## Student and parent dashboard — `pages/dashboard/FamilyDashboard.jsx`

A parent's children are the real links (`GET /api/users/parents/{id}/children`, already loaded by `TenantContext`). The page waits while they load, shows an error with a retry if the call failed, and says "No linked students" only after a successful answer with no child. For a student the id is their own.

| Card / component | Backend endpoint |
|---|---|
| Class (+ number of courses) | `GET /api/students/{id}/placements` (the ACTIVE one), `GET /api/students/{id}/courses` |
| Attendance | `GET /api/attendance/students/{id}/summary` → `attendanceRate`, `totalMarked`, `present/late/absent` (the server's own rate) |
| Balance due | `GET /api/receivables/students/{id}/family-balance` → `totalOutstanding`, `currency`, overdue = items with status `OVERDUE` |
| Next lesson / Today / Next lessons | `GET /api/sessions` (the server scopes it: a student's courses, or ALL of a parent's children's — narrowed here to the picked child's courses) |
| Plan | `GET /api/subscriptions/student/{id}` (a 404 means "no plan yet") |
| Latest notifications | `GET /api/notifications?size=3` |
| ~~Average, marks by subject, upcoming assignments, school news (announcements)~~ | grades/assignments: **no backend**; news is now the person's own notifications |

## Platform dashboard — `pages/dashboard/SuperAdminDashboard.jsx` (unchanged, already real)

`GET /api/platform/stats` (shared with the notification bell, so it is requested once) and `GET /api/platform/stats/growth?months=12`.

## Grades and assignments (updated in Phase 5, 2026-10-09)

Grades, Grade entry, My grades and Assignments — **backend limitation: no service has grades or assignments endpoints**. They no longer use the sample database: each page says it is not available yet and its sidebar entry is hidden (`utils/features.js`). See `PHASE5_REMAINING_GAPS.md`.
