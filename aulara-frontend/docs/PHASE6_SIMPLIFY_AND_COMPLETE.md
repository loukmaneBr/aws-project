# Phase 6 — simplify the platform and complete the requested functions (2026-10-09)

Frontend only. **No backend file was touched** (read only; none was modified today). Every call below uses an endpoint, method, field and capability name that exists in the Spring services; labels were simplified, contracts were not.

## 1. Simpler everyday use (Task 1)

| What | Where |
|---|---|
| Plain-language errors. A refusal that quotes roles or capabilities ("Access denied; requires one of roles [OWNER, ORG_ADMIN]", "requires capability RUN_REPORTS"), a "… not found with id: 12", a rate limit and a server fault now read as one clear sentence, in the person's language. Rule and validation messages the backend wrote to be shown (409/400: "A subject with code X already exists", "email is required") pass through untouched. The backend's own text stays on `ApiError.detail`. | `api/client.js` (`plainMessage`), `context/I18nContext.jsx` (registers the translator) |
| The sidebar only offers what the person can use: Enrollment (needs `MANAGE_ENROLLMENTS`), Reports (needs `RUN_REPORTS` or `VIEW_FINANCE`, and not a branch-limited account), Fees & payments (needs `VIEW_FINANCE` or `RECORD_PAYMENT`), Change requests (needs `DECIDE_CHANGE_REQUESTS`). Before, a person without the capability saw the entry and then a "not available" page. | `components/layout/navConfig.js` |
| Names a person recognises: People for administrators; "Students and parents" for front desk and branch managers; "Students" when limited to a branch; "My timetable" for teachers; "School setup" for the calendar group. | `navConfig.js`, `UsersPage.jsx`, `TimetablePage.jsx` |
| Wording: "Create invoice" → "Fees and payments"; "Put on this charge" → "Apply a payment"; teacher/Reports/Enrollment/branch hints say what to do next. The financial confirmations (void, withdraw, deactivate) are kept. | various |
| Dashboard quick action "Subjects" → "Enrollment" (when allowed). | `SchoolAdminDashboard.jsx` |

No setting or feature the backend lacks was added.

## 2. Enrollment (Task 2)

**Backend (course-service).** Course enrolment `POST|DELETE /api/courses/{courseId}/enrollments[/{studentId}]`, `GET /api/courses/{courseId}/roster` (owner/admin and the course's own teacher; front desk and branch managers get 403 even with the capability, verified live). Class placement `POST|DELETE /api/classes/{classId}/enrollments[/{studentId}]`, `POST /api/classes/{classId}/transfers`, `GET /api/classes/{classId}/roster`, `GET /api/students/{id}/placements`. The write calls all need `MANAGE_ENROLLMENTS` (`CapabilityGuard`); owners and administrators hold it implicitly; a branch-limited holder is confined to the classes the server lists for them. A course that belongs to a class subject is filled by placing the student in the class (the server enrols them in every subject's course in one transaction).

**What was there.** Class placement lived only inside the class page, and course enrolment only inside the Courses page. Both were about to lose their entry (Task 8).

**What exists now.** One sidebar entry, **Enrollment** (`/app/enrollment`, `pages/enrollment/EnrollmentPage.jsx`), for owners, administrators and branch managers / front desk who hold `MANAGE_ENROLLMENTS` (route guard `ProtectedRoute capability`; a teacher, parent, student or staff without it is sent to the dashboard — verified). Two tabs: **Classes** (the academic year — the server's current one, never a guess, any year selectable by hand — and its open classes; a class opens a dialog to add, transfer and withdraw students) and **Other courses** (courses that are not part of a class; each opens the course enrolment dialog; class-subject courses are filled from their class, so a note points to the Classes tab). The roster and enrolment dialogs are the existing ones, moved to `components/enrollment/{ClassRoster,CourseEnrollmentsModal}.jsx` and used by both this page and the screens they came from — no second workflow. Students are found by name through the real search (`GET /api/users?role=STUDENT`), withdrawing asks for confirmation.

**Tests (real data).** Owner: Enrollment listed 1A and 1B for 2026-2027; placed the test student "ZZ Course Test" in class 1B (`POST /api/classes/2/enrollments` → 201, roster and counts refreshed) and withdrew them again after the confirmation dialog (toast "was withdrawn"); the class returned to empty. Staff without the capability (`financestaff.test@`): no sidebar entry, `/app/enrollment` → dashboard. Narrow front desk (`reception.only@`) and branch-limited staff (`zz.branch.staff@`): entry shown. Teacher: redirected.

## 3. Reports (Task 3) — report-access matrix (live-verified against the gateway)

| Report | Endpoint | OWNER | ORG_ADMIN | BRANCH_MANAGER / STAFF |
|---|---|---|---|---|
| Active students, people by role | `GET /api/users/stats` | yes | yes | `RUN_REPORTS` |
| Sessions today, pending change requests | `GET /api/sessions/stats` | yes | yes | `RUN_REPORTS` |
| Plans active / about to run out | `GET /api/subscriptions/stats` | yes | yes | `RUN_REPORTS` |
| Teacher workload (sessions, hours) | `GET /api/sessions/teachers/load` | yes | yes | `RUN_REPORTS` (teacher names are owner/admin only → "Teacher #id") |
| Collected this month, payment count | `GET /api/payments/summary?month=` | yes | yes | `VIEW_FINANCE` |
| Students who owe money | `GET /api/finance/debtors` | yes | yes | `VIEW_FINANCE` |
| Month finance summary (collected, outstanding, aging, by branch) | `GET /api/finance/summary` | yes | yes | **no** (403: owner/admin only) |
| To-handle queue (attendance with no plan) | `GET /api/subscriptions/unentitled` | yes | yes | **no** |
| Plan usage vs allowance | `GET /api/organization/usage` | yes | yes | **no** |
| Audit trails (users, school structure, scheduling, finance, organization) | `GET /api/*/audit` | yes | yes | **no** (shown on their own pages, not under Reports) |
| The school's own subscription and invoices | `GET /api/organization/subscription`, `/invoices` | yes | **no** (owner only) | **no** |

`pages/reports/ReportsPage.jsx` (the existing page, fixed rather than rebuilt): each block is requested **only** if the person's capability allows it (no 403 is provoked), the money section is the existing finance summary for owner/admin (the same component Fees uses, extracted to `components/fees/FinanceSummary.jsx`) and the three figures `VIEW_FINANCE` can read for everyone else. The sidebar entry exists only for someone who can read at least one report.

**Branch scope.** None of these answers is split by branch (`stats`, `summary`, `debtors`, `load` are school-wide on the server). A **branch-limited** account is therefore shown an explanation instead of the whole school's figures (and no sidebar entry); this branch was verified by reading and reasoning, not live: no branch-limited account with `RUN_REPORTS` exists in the demo school.

**Not supported by the backend, so not shown:** school-wide attendance rate, new-student counts, anything per branch, an export/download of any of these (the only export is the owner's full data export in Settings, owner only). Also fixed: the workload "Hours" column showed 2 for 105 minutes (now 1.8).

## 4. Teacher timetable (Task 4)

Backend: `GET /api/sessions?scope=past|today|upcoming` is scoped by role (a teacher gets only their own sessions), `GET /api/courses?mine=true`, `POST /api/sessions/{id}/change-requests` (teacher only, own session). A teacher cannot read rooms or templates (403) and cannot cancel, reschedule or substitute — no such controls are offered. Session times are school-local (no offset), read as local.

It already worked; what changed: the entry is **My timetable**; the header says what to do; the badge no longer says "2 sessions this week" when both are cancelled (the server's `my-stats` count includes cancelled sessions) — it counts planned and held sessions from the list itself and says "No sessions this week · 2 cancelled or moved"; a period with nothing scheduled says so under the calendar. Tested as `teacher@horizon.edu` (month and week views show only their sessions, cancelled ones struck through).

## 5. Parent "My plans" (Task 5)

**Endpoint and rule.** `GET /api/subscriptions/student/{studentId}` (subscription-service `currentOf`): the student's **single most recent plan** (newest created, whatever the course); the student themselves, a guardian, an administrator or a `MANAGE_SUBSCRIPTIONS` holder may read it (a stranger's child → 403). Its **404 "Subscription for student not found"** means the student has no plan at all. A school's own subscription is a different domain (organization-service, owner only) and is never shown here.

**What I found.** For a child that has a plan the page was already correct (checked with `adam.dubois@family…`: 1A · Mathematics, Active, 9 / 10 sessions, DZD 15,000), the child switcher works (`hamza.toumi@family…`, two children, each switch requests the other child's plan), and the demo parent `parent@horizon.edu` (child Lucas Khelifi, id 653) really has **no plan record** (404) — "No plan yet" is the true answer, not missing data. The weaknesses were: any 404 was read as "no plan" (a missing route would have been called an empty plan), other errors were a bare line with no retry, a plan without a course would have shown "Course #", and a future-dated plan said just "Active". Fixed: "no plan" only when the 404 is the server's own message; other errors show with a retry; "All courses" for a plan with no course; "Starts on <date>" for a plan that has not begun. **Backend limit:** a family cannot see a child's other plans (no endpoint lists them), so only the most recent is shown, as the page's footnote says. Renewal and new-plan requests stay (`POST /api/subscriptions/{id}/renew` → 202, `POST /api/subscriptions/plan-requests`).

## 6. Student list for staff and branch managers (Task 6)

**Backend.** `GET /api/users?role=STUDENT|PARENT` is open to front desk and branch managers (no capability), with search `q`, `status`, `sort`, `page`, `size` — and it is **school-wide**: `UserService.search` ignores branch scope. `GET /api/classes` and its rosters are confined to a person's branches (plus whole-school classes).

**Frontend.** The existing People page, titled for the role (see §1). A front desk or branch manager with the **whole school**: the server list as before (students tab first, parents tab, search, status filter, 15 per page; branch manager verified: 161 students, 11 pages). A **branch-limited** one: the school-wide search is never called for them; they see the students placed in the running year's classes the server lists for them (`GET /api/classes?academicYearId`, `GET /api/classes/{id}/roster`), with search and paging in the table, and a line saying a student appears once placed in a class (with a link to Enrollment). Verified with the branch-limited `zz.branch.staff@` (Downtown Campus): one student, no `/api/users` request. Limits: a student not yet placed in a class is not listed for a branch-limited account; no parents tab for them (parents have no branch link the server exposes).

## 7. Owner Fees and Payments (Task 7)

Two separate domains, kept separate. **School ⇄ families:** sidebar *Finance → Fees & payments* (`/app/fees`) and *Student plans*. **School ⇄ platform:** *Settings → Plan & billing* (`GET /api/organization/subscription`, `/invoices`, `/usage`, `/plans`, owner only; "Fees your families pay to the school are a separate ledger"); no payment to the platform can be made in the app (the backend only records invoices).

| Function | Endpoint | Status |
|---|---|---|
| Month summary (collected, outstanding, aging, by branch) | `GET /api/finance/summary` | **working** (live: DZD 26,000 outstanding) |
| Debtors list with paging and a minimum | `GET /api/finance/debtors` | **working** |
| Charges list (status filter, paging) | `GET /api/charges` | **working** |
| A student's balance, charges, payments, plan | `GET /api/receivables/students/{id}/balance`, `/api/payments`, `/api/subscriptions/student/{id}` | **working** (student 789: paid, voided with reasons, receipts) |
| Payments of a month and the month total | `GET /api/payments`, `/api/payments/summary` | **working** |
| Receipts (view) | `GET /api/receipts/{id}` | **working** (API read verified) |
| Finance history | `GET /api/finance/audit` | **working** |
| School's own subscription, invoices, usage, plan menu | `/api/organization/subscription|invoices|usage|plans` | **working** (owner) |
| New charge, installment plan, record payment, issue receipt, void a charge, apply a payment | `POST /api/charges`, `/installment-plan`, `/api/payments` (with an `Idempotency-Key`), `/api/receipts`, `/api/charges/{id}/void`, `/allocations` | **wired to the correct endpoints, request fields match the backend DTOs; not executed** (would create real financial records) |
| Pay the platform's invoices online; any payment provider | — | **unsupported** by the backend |

Currency always comes from the server (summary, charge, balance); nowhere is one assumed. Owner-only: void, apply a payment by hand, finance history (the server refuses everyone else).

## 8. Classes, Levels and Subjects (Task 8)

Removed as standalone management functions: the sidebar entries (Classes — admin and teacher; Levels; Subjects), the Classes and class-detail routes (old addresses lead to Enrollment), the Levels and Subjects sections (their code was deleted from the structure page; old addresses lead to Academic years), the "Subjects" quick action. **Still used internally, on purpose:** the class list and class placement (Enrollment), levels and classes on the dashboard, class-subject courses (Courses, Enrollment, timetable names), subject qualifications in the teacher form, placements in the student form. Not touched in the backend: every `/api/classes`, `/api/levels`, `/api/subjects` endpoint exists unchanged. **Consequence:** with their pages gone, a class, level or subject can no longer be created or edited from the app (the server still allows it). The now-unreferenced files, kept in the tree (nothing deleted this phase): `pages/management/ClassesPage.jsx`, `pages/management/ClassDetailPage.jsx`, `components/classes/ClassFormModal.jsx`.

## 9. Contracts (Task 9)

No endpoint was added or renamed; no frontend alias exists. New code calls only: `/api/classes`, `/api/classes/{id}/roster|enrollments|transfers`, `/api/courses`, `/api/courses/{id}/enrollments|roster`, `/api/academic-years`, `/api/academic-years/current`, `/api/levels`, `/api/users` (search), `/api/users/stats`, `/api/sessions/stats`, `/api/sessions/teachers/load`, `/api/subscriptions/stats`, `/api/subscriptions/student/{id}`, `/api/payments/summary`, `/api/finance/debtors|summary`, plus those listed in §7. Capability names are the backend's (`MANAGE_ENROLLMENTS`, `RUN_REPORTS`, `VIEW_FINANCE`, `RECORD_PAYMENT`, `DECIDE_CHANGE_REQUESTS`, …).

## 10. Tests (2026-10-09, real backend, demo school)

Accounts: owner, org admin, branch manager and staff (whole school), `zz.branch.staff@` (staff limited to Downtown Campus, capabilities `MANAGE_ENROLLMENTS`, `MANAGE_SUBSCRIPTIONS`, `RECORD_PAYMENT`, `MARK_ATTENDANCE`), `financestaff.test@` (staff without enrollment: `VIEW_FINANCE`, `RUN_REPORTS`), `reception.only@`, teacher, parent with one child, parents of children with and without plans, a two-child parent, student, platform operator (stored session). Results are in each section above. Also: real login form (wrong password still "Incorrect email or password.", correct login for a branch manager); old addresses `/app/classes`, `/app/classes/1`, `/app/structure/levels|subjects` redirect; teacher refused from Enrollment and Reports; dashboards (owner, branch manager, teacher, parent) unchanged; platform console loads (12 schools).

**Not verified, honestly:** a **branch-limited account holding `RUN_REPORTS`** or a **branch-limited branch manager** (none exists; the branch-limited staff account covers the same code path for the student list and enrollment); a **parent of a child with several plans** (none exists, and the backend returns only the latest); the financial **write** operations (§7); the platform operator's password login — the backend itself answers 401 for `superadmin@aulara.app / demo1234` (checked with curl), so the console was tested with the stored valid session; French and Arabic text checked by key coverage, not by eye.
