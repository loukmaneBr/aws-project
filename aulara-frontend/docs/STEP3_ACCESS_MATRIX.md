# Step 3 — who sees what, and what the backend answers (re-run in Step 4)

> **Update 2026-10-11 — business rule: a TEACHER holds no capabilities.** A teacher works only on their own sessions, so the app never offers or sends capabilities or presets for a teacher, and ignores any capability the server lists for one (`hasCapability` is false for a TEACHER). The two "TEACHER (RECEPTION)" columns and the section "A teacher who holds capabilities" below are the **server's** answers measured in Step 3 (what the backend would allow a teacher it had given capabilities to); they are **no longer a supported configuration** and no screen follows them: no capability-gated menu entry or route (Enrollments, Payments, Schedule's rooms, holidays, templates and change requests, Reports, Courses, Subscriptions) appears for a teacher. The three test teachers that held capabilities were reset to none with `PATCH /api/users/{id}/capabilities`. Kept by decision as D41 in `docs/DEFERRED.md`; the backend gap is item 21 of `docs/BACKEND_ISSUES.md`. The menu of each role is in `docs/SIDEBAR_FEATURES.md`.

Measured on the backend-7 test stack (project `aulara7`) with one disposable user per role. Roles and capabilities come only from `GET /api/users/me` (the role from the login answer). Every cell is `visible · backend answer`:

- **Y** the screen / button is offered, **–** it is not.
- The backend answer is the real HTTP status of the call the screen would make. A guard answers **403** before anything else, so a dummy target that answers 400/404 means the guard let the caller through: those are written `404*` / `400*`.
- A `Y` next to a 403 never appears below, except the student-search boxes (a teacher holding RECORD_PAYMENT or MANAGE_ENROLLMENTS is refused the search; the box then says so instead of "no match").

## The test users and the capabilities each held

| Column | User | Role | Capabilities held (read from `GET /api/users/me`) |
|---|---|---|---|
| OWNER | admin@aulara.local | OWNER | all, implicitly (the list is empty) |
| ORG_ADMIN | step3.orgadmin@aulara.demo | ORG_ADMIN | all, implicitly |
| BRANCH_MGR (BRANCH_LEAD) | step3.branchmgr@aulara.demo, branch 1 | BRANCH_MANAGER | preset BRANCH_LEAD = ["MANAGE_SCHEDULE_TEMPLATES","MANAGE_ROOMS","MANAGE_ENROLLMENTS","RECORD_PAYMENT","DECIDE_CHANGE_REQUESTS","MARK_ATTENDANCE","MANAGE_SUBSCRIPTIONS","VIEW_FINANCE","MANAGE_COURSES","RUN_REPORTS","MANAGE_SESSIONS"] |
| BRANCH_MGR (no capabilities) | step4.bmnone@aulara.demo, branch 1 | BRANCH_MANAGER | none (created with an explicit empty list) |
| STAFF (RECEPTION) | step3.reception@aulara.demo | STAFF | preset RECEPTION = ["MARK_ATTENDANCE","MANAGE_ENROLLMENTS","MANAGE_SUBSCRIPTIONS","RECORD_PAYMENT"] |
| (front desk, FINANCE) | step3.finance@aulara.demo | STAFF | preset FINANCE = ["RECORD_PAYMENT","VIEW_FINANCE","RUN_REPORTS"] (last table only) |
| (front desk, none) | step3.barestaff@aulara.demo | STAFF | none (last table only) |
| TEACHER (none) | sarah@aulara.demo | TEACHER | none |
| TEACHER (RECEPTION) | step4.uiteacher@aulara.demo | TEACHER | preset RECEPTION = ["MARK_ATTENDANCE","MANAGE_ENROLLMENTS","MANAGE_SUBSCRIPTIONS","RECORD_PAYMENT"] (created through the "New person" form) |
| PARENT | karim@aulara.demo | PARENT | none (the field is absent) |
| STUDENT | adam@aulara.demo (adult) | STUDENT | none (the field is absent) |
| PLATFORM_ADMIN | the platform operator | PLATFORM_ADMIN | none (separate token) |

The presets, from `GET /api/users/capabilities/catalog`: RECEPTION = RECORD_PAYMENT, MARK_ATTENDANCE, MANAGE_ENROLLMENTS, MANAGE_SUBSCRIPTIONS; FINANCE = RECORD_PAYMENT, VIEW_FINANCE, RUN_REPORTS; BRANCH_LEAD = everything except MANAGE_USERS (11 capabilities). `MANAGE_USERS` is never offered.

## Screens (menu entry · answer to the call the screen makes)

| Screen (call) | OWNER | ORG_ADMIN | BRANCH_MGR (BRANCH_LEAD) | BRANCH_MGR (no capabilities) | STAFF (RECEPTION) | TEACHER (none) | TEACHER (RECEPTION) | PARENT | STUDENT | PLATFORM_ADMIN |
|---|---|---|---|---|---|---|---|---|---|---|
| People (`GET /api/users`; desk roles with `?role=STUDENT`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Teachers (`GET /api/users?role=TEACHER`) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Branches, write (`PUT /api/organization/branches/{id}`) | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Enrollment (`POST /api/groups/{id}/enrollments`) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | –·403 | Y·404* | –·403 | –·403 | –·403 |
| Courses list (`GET /api/courses`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·200 | –·200 | –·200 | –·200 | –·403 |
| School setup: Rooms and Holidays (`GET /api/rooms`, `/api/holidays`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Timetable (`GET /api/sessions`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 |
| Attendance (`GET /api/sessions/{id}/attendance`; teachers: their own session) | Y·200 | Y·200 | Y·200 | –·403 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 |
| Change requests (`GET /api/change-requests`) | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Reports (`GET /api/sessions/stats`) | Y·200 | Y·200 | –·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Fees: ledger, debtors, payments (`GET /api/charges`) | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Fees: record a payment or charge (`POST /api/payments`) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | –·403 | Y·404* | –·403 | –·403 | –·403 |
| Student plans page (`GET /api/renewal-requests`) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Notifications (`GET /api/notifications`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 |
| My classes (`GET /api/sessions/my-stats`) | –·403 | –·403 | –·403 | –·403 | –·403 | Y·200 | Y·200 | –·403 | –·403 | –·403 |
| Family: My courses / plans / attendance / payments (`GET /api/subscriptions/student/{self or child}`) | –·200 | –·200 | –·200 | –·403 | –·200 | –·403 | –·200 | Y·200 | Y·200 | –·403 |
| Platform console (`GET /api/platform/stats`) | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | Y·200 |
| Settings → School profile, Activity, Plan & billing (usage, plans) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Settings → Plan & billing: subscription and invoices | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Settings → Data & exit (export, offboarding) | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |

## Actions

| Action (call) | OWNER | ORG_ADMIN | BRANCH_MGR (BRANCH_LEAD) | BRANCH_MGR (no capabilities) | STAFF (RECEPTION) | TEACHER (none) | TEACHER (RECEPTION) | PARENT | STUDENT | PLATFORM_ADMIN |
|---|---|---|---|---|---|---|---|---|---|---|
| List people with no role filter | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| List people `role=STUDENT` or `PARENT` | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Create an OWNER or an ORG_ADMIN | Y·400* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| **Create a BRANCH_MANAGER** (offered always to those two; was hidden in a one-branch center) | Y·400* | Y·400* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Create a STAFF or a TEACHER (branch manager: own branches, no capabilities) | Y·400* | Y·400* | Y·400* | Y·400* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Create a PARENT or a STUDENT | Y·400* | Y·400* | Y·400* | Y·400* | Y·400* | –·403 | –·403 | –·403 | –·403 | –·403 |
| Edit, deactivate, reactivate a person | Y·404* | Y·404* | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 |
| **Capability picker and presets** (`GET /api/users/capabilities/catalog`); not offered for a TEACHER since 2026-10-11 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Edit someone's capabilities (`PATCH /api/users/{id}/capabilities`; STAFF, BRANCH_MANAGER, TEACHER) | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Replace a minor's guardians | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Bulk import and the people history | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Edit the school profile (`PATCH /api/organization`) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| `adminsMayEditBranding` switch | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Branding: tagline, colours, **levels, highlights**, logo, cover, photos (ORG_ADMIN: only while the owner allows it; the save of a barred admin leaves them all out, and they show as disabled) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Aulara subscription and invoices | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Usage and plan menu | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Export all data | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Request offboarding (not called for the owner: it files a real request) | Y·not called | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Edit or archive a course, edit a group (MANAGE_COURSES) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| "New course" (MANAGE_COURSES) | Y·404* | Y·404* | –·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Enrol / withdraw (MANAGE_ENROLLMENTS) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | –·403 | Y·404* | –·403 | –·403 | –·403 |
| Search students by name (Fees, Enrollment pickers; teachers get the "not available" message) | Y·200 | Y·200 | Y·200 | –·200 | Y·200 | –·403 | Y·403 | –·403 | –·403 | –·403 |
| New session, cancel, reschedule, "Generate now" (MANAGE_SESSIONS) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Substitute a teacher (needs the teacher list) | Y·404* | Y·404* | –·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Weekly templates: read | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Weekly templates and holidays: change (MANAGE_SCHEDULE_TEMPLATES) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Rooms: add / edit (MANAGE_ROOMS) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Approve / reject a change request (DECIDE_CHANGE_REQUESTS) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Mark attendance (the session's teacher, or MARK_ATTENDANCE) | Y·200 | Y·200 | Y·200 | –·403 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 |
| Correct a finalized mark (OWNER, ORG_ADMIN, STAFF only) | Y·404* | Y·404* | –·403 | –·403 | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 |
| Record a payment, create a charge or plan, issue a receipt (RECORD_PAYMENT) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | –·403 | Y·404* | –·403 | –·403 | –·403 |
| Void a charge, allocate, finance summary and history (admins only) | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Create or renew a student plan (MANAGE_SUBSCRIPTIONS) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | –·403 | Y·404* | –·403 | –·403 | –·403 |
| Plan requests, all plans, unentitled queue (admins only) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Send a notice (`POST /api/notifications/broadcast`) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Dashboard figures (users, plans, sessions: RUN_REPORTS) | Y·200 | Y·200 | –·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Ask for a plan (`POST /api/subscriptions/plan-requests`; a student for themselves answers 202) | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | Y·404* | Y·202 | –·403 |

## The three kinds of front desk (same role, different capabilities)

| Screen / action | STAFF (RECEPTION) | STAFF (FINANCE) | STAFF (none) |
|---|---|---|---|
| Menu: Enrollment | Y·404* | –·403 | –·403 |
| Menu: Attendance (only with MARK_ATTENDANCE) | Y·200 | –·403 | –·403 |
| Menu: Fees & payments | Y (record only) | Y (ledger and record) | –·403 |
| Fees ledger (`GET /api/charges`) | –·403 | Y·200 | –·403 |
| Record a payment | Y·404* | Y·404* | –·403 |
| Create or renew a student plan | Y·404* | –·403 | –·403 |
| Look up a student's plan (`GET /api/subscriptions/student/{id}`) | Y·200 | Y·200 | –·403 |
| Menu: Reports | –·403 | Y·200 | –·403 |
| Change requests, rooms, sessions, templates | –·403 | –·403 | –·403 |
| People: families only (`GET /api/users?role=STUDENT`) | Y·200 | Y·200 | Y·200 |

## A teacher who holds capabilities — RETIRED (2026-10-11): the server's answers only

The server accepts delegated capabilities for TEACHER, **but the app no longer offers them** (business rule: teachers hold none; the "New person" form and the capability checklist are shown for branch managers and front desk only, and nothing in the app unlocks a screen for a teacher). What follows is what was measured in Step 3 for a teacher the backend had given capabilities to — kept as evidence for the backend issue, not as behavior of the app. Before the rule, the menu offered the screens a capability unlocks, under the same headings and by the same rules as for front desk; a teacher without the capability is sent back to the dashboard from the address.

| Capability | Menu entry / route a teacher gets | Answer for the call it makes |
|---|---|---|
| MANAGE_ENROLLMENTS | Management → Enrollment (`/app/enrollment`) | `POST /api/groups/{id}/enrollments` 404* (guard passed) |
| RECORD_PAYMENT or VIEW_FINANCE | Finance → Fees & payments (`/app/fees`) | record 404*, charges ledger 403 (no VIEW_FINANCE) |
| MANAGE_SUBSCRIPTIONS | create or renew a plan inside Fees | `POST /api/subscriptions` 404* (guard passed); plan lookup 200 |
| MARK_ATTENDANCE | Attendance (a teacher always has it for their own sessions) | own session 200 |
| DECIDE_CHANGE_REQUESTS | Academics → Change requests | no menu entry without it; 403 for this teacher |
| RUN_REPORTS or VIEW_FINANCE | Academics → Reports | no menu entry without it; 403 for this teacher |
| MANAGE_COURSES | Management → Courses | no menu entry without it; 403 for this teacher |
| MANAGE_SESSIONS, MANAGE_SCHEDULE_TEMPLATES, MANAGE_ROOMS | none yet (`docs/DEFERRED.md` D18: the timetable, rooms, holidays and templates are rebuilt in Step 8, and their lists are readable by owners, administrators, branch managers and front desk only) | — |

What the server still refuses a teacher by role, whatever the capability: listing students or parents (`GET /api/users?role=STUDENT` → 403), so the student search by name says "not available to your account" and a student number can be typed instead; listing teachers, rooms, holidays and templates; reading another teacher's group roster.

## Differences kept on purpose

1. **Reports for a person limited to branches.** The statistics routes answer 200 for a branch manager but cover the whole school, so the menu entry and the dashboard figures stay hidden for anyone with branches (`docs/DEFERRED.md` D16, "kept by decision").
2. **Substituting a teacher** is offered to owners and administrators only: choosing the substitute needs the teacher list (D17, "kept by decision").
3. **"New course" for a branch manager.** The server asks for MANAGE_COURSES; the button is administrators-only because the old course form needs a teacher, level and capacity. Fixed with the course form in Step 7 (D15).
4. **Student lists for a branch-limited branch manager** use the same school-wide `GET /api/users?role=STUDENT` (with `q` and paging) as everyone, because the backend has no branch-scoped student list (D19, closed in Step 6).

## Capability grants reach the person in two steps

`GET /api/users/me` shows a granted capability at once, but the access token the person already holds still carries the old list until its next refresh (at most an hour). In that window the screen is offered and the server answers 403.

- **Early refresh (Step 4).** When a 403 names a capability (`Access denied; requires capability X`, or the call is one of the attendance or student-plan reads that declare which capability they need) and `/api/users/me` already lists it, the client renews the access token once and repeats the call once. It never does more than one of each per call, waits at least 30 seconds between early renewals, and a 403 that still stands shows the "Not available to your account" state.
- Checked live with a staff member granted MARK_ATTENDANCE after signing in: `GET /api/sessions/1/attendance` 403 → `POST /api/users/refresh` 200 → `GET /api/users/me` 200 → the same call 200, and the attendance sheet opened. With every attendance read forced to 403: one renewal, one repeat, then the not-available state; opening it again within 30 seconds made no further renewal.
- The profile is also re-read with every scheduled token refresh, so the screens follow within the hour even without a 403.
