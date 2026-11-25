# Step 16 — screens per role, measured (2026-10-10)

> **Update 2026-10-11.** Two changes since this walk, both re-walked in the browser with the same method (every role signed in, its sidebar read, every route visited by address, the API calls of each page recorded: **0 refused calls, 0 error cards** for the staff roles, the teacher, the parent and the platform console):
>
> 1. **Business rule: a teacher holds no capabilities** (D41). The row "TEACHER with RECEPTION" below no longer exists as a configuration: a teacher's menu is always *Dashboard · My classes · My timetable · Attendance · Notifications · Settings*, and no capability-gated address (Enrollments, Payments, Schedule, Reports, Courses, Subscriptions, Users…) opens for a teacher — checked with a teacher whose `/me` still listed four capabilities (the menu stayed at six entries and the eight gated addresses all went back to the dashboard), then again after the capabilities were reset.
> 2. **The school sidebar was reorganised** (Network / Teaching / Revenue / Oversight, Settings). The sidebar column of the table below describes the Step 16 menus; **the current menus and where every feature lives are in `docs/SIDEBAR_FEATURES.md`**. In short: owner and administrator see Dashboard · Organization · Branches · Users · Courses · Enrollments · Schedule · Attendance · Subscriptions · Payments · Billing · Notifications · Reports · Audit log · Settings; a branch manager with capabilities (branch-limited) sees Students and parents · Courses · Enrollments · Schedule · Attendance · Payments · Notifications · Settings; front desk with RECEPTION the same; finance Students and parents · Courses · Schedule · Payments · Reports · Notifications · Settings; a staff member with no capability Students and parents · Courses · Schedule · Notifications · Settings.

Every experience was walked in the browser (the real app, light mode, English) and checked against what the backend answers to the same person. Two measurements, side by side:

- **The screens**: each role signed in, its sidebar read, **every one of the 26 app routes** visited by address (the ones in its menu and the ones that are not), with the API calls of each page recorded (status, and whether any went to a removed or internal route), and the buttons of each main screen read (`scratchpad/crawler`, run in the browser pane).
- **The server**: the 85-probe matrix of Step 3 re-run against the live aulara7 stack with 12 principals (`step3-probe.mjs`). **Every answer is identical to the Step 3 run** (one probe, "trigger generation", is skipped now because templates exist). Reads that need a real target were measured as they are; writes were sent to a target that does not exist, so a 400 / 404 / 409 means "the guard let this person through" (marked `*`) and a 403 means "refused before anything else".

## Result

| Check | Result |
|---|---|
| Menu entries reached | Every menu entry of every role loaded with **0 error cards** (`role=alert` count 0, no "Could not load", no "Try again") |
| Calls refused (4xx) while using a role's own screens | **None** for the 11 school experiences and the platform. The only 4xx in the whole walk are the expected ones on the public pages (an unknown school is a 404, a bad confirmation link a 400) |
| Calls to removed or internal routes (`/api/levels`, `/api/academic-years`, `/api/classes`, `/placements`, messages, `/api/platform/notices`, `roster-ids`, `course-ids`, `group-ids`, `subscriptions/entitlements`) | **0**, for every role and route |
| A role reaching something it is not allowed | **None**: every route outside a role's menu either sends it back to its dashboard, or shows the "Not available to your account" state, or (the placeholder pages) says "Not available yet" |
| A role missing something it is allowed | The cases below, each one deliberate and recorded |

## What each experience sees (the sidebar, exactly)

| Experience (account) | Sidebar | Settings tabs |
|---|---|---|
| Public (no account) | Landing (Schools directory, Pricing, About, Contact, "Register your school"), a school's page, Login, Sign up, Forgot / Reset password, Verify. `/app/…` sends to `/login` | — |
| OWNER (admin@aulara.local) | Dashboard · People · Teachers · Branches · Enrollment · Courses · Rooms · Holidays · History · Timetable · Attendance · Change requests · Reports · Fees & payments · Student plans · Notifications · Settings | School profile · Plan & billing · Activity · **Data & exit** · Notifications · Language · Appearance · My profile |
| ORG_ADMIN | the same 17 entries | the same, **without** Data & exit; Plan & billing shows usage and plans only (no subscription or invoice call is made) |
| BRANCH_MANAGER with capabilities (preset BRANCH_LEAD, branch 1) | Dashboard · Students and parents · Enrollment · Courses · Rooms · Holidays · Timetable · Attendance · Change requests · Fees & payments · Notifications · Settings | Notifications · Language · Appearance · My profile |
| BRANCH_MANAGER without capabilities | Dashboard · Students and parents · Courses · Rooms · Holidays · Timetable · Notifications · Settings | the same four |
| STAFF with RECEPTION | Dashboard · Students and parents · Enrollment · Courses · Rooms · Holidays · Timetable · Attendance · Fees & payments · Notifications · Settings | the same four |
| STAFF with FINANCE | Dashboard · Students and parents · Courses · Rooms · Holidays · Timetable · Reports · Fees & payments · Notifications · Settings | the same four |
| STAFF with no capability | Dashboard · Students and parents · Courses · Rooms · Holidays · Timetable · Notifications · Settings | the same four |
| TEACHER with no capability (sarah) | Dashboard · My classes · My timetable · Attendance · Notifications · Settings | the same four |
| TEACHER with RECEPTION | *(retired 2026-10-11 — a teacher holds no capabilities; the menu is the same as the row above)* | — |
| PARENT with 2 children (karim: Lucas, Emma) | Dashboard · Schedule · My courses · My plans · Attendance · Payments · Notifications · Settings, plus the child switcher; **both children** were opened: dashboard, schedule, courses, plans, attendance and payments load for each with no error | the same four |
| adult STUDENT (adam) | the same 8 entries, about themselves | the same four |
| PLATFORM_ADMIN | Dashboard · Notifications · Schools · Signup requests · Subscription plans · Public directory · Audit log · Settings; a school opens to Overview · Profile & branding · Plan & billing · Lifecycle & support · Activity | Language · Appearance · My profile |

## What happens at an address that is not in a role's menu

- A **different kind of person** (a teacher at `/app/users`, a parent at `/app/fees`, the platform at `/app/users`): sent back to the dashboard (`/app`).
- The **same kind of person without the capability** (STAFF or BRANCH_MANAGER at `/app/attendance`, `/app/change-requests`, `/app/reports`, `/app/fees`; a branch-limited manager at `/app/reports`; the platform at `/app/timetable` or `/app/notifications`): the page's own explanatory state ("Not available to your account", "Reports cover the whole school…", "This section belongs to a school"), never an error card.
- **Placeholders, not in any menu**: `/app/grades` (school roles), `/app/assignments` and `/app/grade-entry` (teachers), `/app/my-grades` (family) say "Not available yet: the school server does not store marks". They make no call.
- Owner-only tabs and history views simply do not exist for the other roles (`/app/structure/history` sends a branch manager or front desk to Rooms).

## Screen / action by role — the screen offers it (Y or –) and what the server answers

`Y·200` offered and the server answers 200; `Y·404*` offered, the guard let the call through (dummy target); `–·403` not offered and the server would refuse it. A `Y·403` or a `–` next to a pass would be a problem: there are none except the deliberate ones listed after the table.

| Screen / action | OWNER | ORG_ADMIN | BRANCH_MGR (LEAD) | BRANCH_MGR (none) | STAFF reception | STAFF finance | STAFF (none) | TEACHER + reception | TEACHER | PARENT | STUDENT | PLATFORM |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| People menu: students and parents (`GET /api/users?role=STUDENT`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Teachers menu (`GET /api/users?role=TEACHER`) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| New person, edit, deactivate a family member (`POST /api/users` STUDENT) | Y·400* | Y·400* | Y·400* | Y·400* | Y·400* | Y·400* | Y·400* | –·403 | –·403 | –·403 | –·403 | –·403 |
| Create a STAFF or TEACHER (`POST /api/users`) | Y·400* | Y·400* | Y·400* | Y·400* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Create an OWNER / ORG_ADMIN (`POST /api/users`) | Y·400* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Edit capabilities, capability catalog | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Import and people history (`GET /api/users/imports`) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Branches menu, add / edit (`GET /api/organization/branches`) | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Courses menu (`GET /api/courses`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·200 | –·200 | –·200 | –·200 | –·403 |
| New course, edit, archive, edit a group (MANAGE_COURSES) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Enrollment menu, enrol / withdraw (MANAGE_ENROLLMENTS) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | –·403 | –·403 | Y·404* | –·403 | –·403 | –·403 | –·403 |
| Rooms and Holidays menu (`GET /api/rooms`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Add / edit a room (MANAGE_ROOMS) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Add / remove a holiday (MANAGE_SCHEDULE_TEMPLATES) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Timetable (`GET /api/sessions`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 |
| New session, "Generate now", cancel (MANAGE_SESSIONS) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Reschedule (MANAGE_SESSIONS) | Y·404* | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Substitute a teacher (needs the teacher list; D17) | Y·404* | Y·404* | –·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Weekly templates tab, read (`GET /api/schedule-templates`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Teacher availability: "Working hours" / "My working hours" | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | Y·200 | Y·200 | –·403 | –·403 | –·403 |
| Attendance menu, mark (the session's teacher or MARK_ATTENDANCE) | Y·200 | Y·200 | Y·200 | –·403 | Y·200 | –·403 | –·403 | Y·200 | Y·200 | –·403 | –·403 | –·403 |
| Correct a finalized mark (OWNER, ORG_ADMIN, STAFF) | Y·404* | Y·404* | –·403 | –·403 | Y·404* | –·404* | –·404* | –·403 | –·403 | –·403 | –·403 | –·403 |
| Change requests menu, approve / reject (DECIDE_CHANGE_REQUESTS) | Y·200 | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Reports menu (`GET /api/sessions/stats`; branch-limited people stay out, D16) | Y·200 | Y·200 | –·200 | –·403 | –·403 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Fees menu: ledger, debtors, payments (VIEW_FINANCE) | Y·200 | Y·200 | Y·200 | –·403 | –·403 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Fees: record a payment, create a charge or plan (RECORD_PAYMENT) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | Y·404* | –·403 | Y·404* | –·403 | –·403 | –·403 | –·403 |
| Fees: void, allocate, summary, history (admins) | Y·404* | Y·404* | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Create / renew a student plan (MANAGE_SUBSCRIPTIONS) | Y·404* | Y·404* | Y·404* | –·403 | Y·404* | –·403 | –·403 | Y·404* | –·403 | –·403 | –·403 | –·403 |
| Student plans menu: requests, all plans, unentitled queue (admins) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Notifications menu (`GET /api/notifications`) | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | Y·200 | –·403 |
| Send a notice (`POST /api/notifications/broadcast`) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Settings: school profile, activity, plan and billing (usage, plans) | Y·200 | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Settings: Aulara subscription and invoices (owner) | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| Settings: data export and offboarding (owner) | Y·200 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 |
| My classes (`GET /api/sessions/my-stats`) | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | Y·200 | Y·200 | –·403 | –·403 | –·403 |
| Family screens: my / my child's courses, plans, attendance, payments (`GET /api/subscriptions/student/{id}`) | –·200 | –·200 | –·200 | –·403 | –·200 | –·200 | –·403 | –·200 | –·403 | Y·200 | Y·200 | –·403 |
| Ask for a plan or a renewal (`POST /api/subscriptions/plan-requests`) | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | Y·202 | Y·202 | –·403 |
| Platform console (`GET /api/platform/stats`) | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | –·403 | Y·200 |

## Where the screen offers less than the server would allow (all deliberate)

1. **Courses list for a teacher, parent or student** (the server answers 200 to anyone signed in): they have their own screens (My classes, My courses); the school's course list is a management screen.
2. **Reports for a branch-limited manager** with RUN_REPORTS: the statistics are school-wide, so the menu and the dashboard figures stay hidden (D16, kept by decision). The page, if opened by address, says so.
3. **Substitute a teacher for a branch manager**: choosing the substitute needs the teacher list, which a branch manager cannot read (D17, kept by decision).
4. **Correct a finalized mark for STAFF without MARK_ATTENDANCE** (finance, no capability): the server's rule is by role (OWNER, ORG_ADMIN, STAFF), but without the capability the attendance sheet itself is refused (403), so there is nothing to correct from.
5. **A person's own plan lookup for staff** (`GET /api/subscriptions/student/{id}`, 200): it feeds the Fees and Enrollment screens; the family screens (My plans…) are for the person and their children only.

## Two probe artefacts, re-measured

"Teacher availability" and "Ask for a plan" were first sent with another person's id (403 for a teacher reading a colleague, 403 for a student asking for someone else). With the person's own id: a teacher reads their own availability 200 (and a colleague's 403), a student asks for a plan for themselves 202 (for another student 403), a parent for their own child 202 (for a child that is not theirs 403).

## What the walk found besides the matrix

- **D39 (backend note)** — see `docs/DEFERRED.md`.
- The parent dashboard showed "Balance due — Could not load · Try again" once, early in the session, when the family-balance call answered 403 for a parent of that child; a few minutes later the same call answered 200 for both parents and both children (and 403 for a child that is not theirs). The card handled it as designed (a dash and a retry), and it recovered on its own.
