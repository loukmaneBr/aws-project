# Phase 5 — remaining frontend gaps (2026-10-09)

Frontend only. **No backend file was touched** (the backend was only read).

## 1. Grades, Grade entry, My grades, Assignments — unavailable (backend limitation)

**What the backend lacks.** Checked again in every service (user, course, session, subscription, payment, notification, organization): there is no grades, gradebook, report-card, marks or assignments controller, entity, table or route. The only mentions are comments in `StructureController` (closing a term "locks its grades", with nothing behind it). Through the gateway, `GET /api/grades`, `/api/assignments`, `/api/courses/1/grades`, `/api/gradebook`, `/api/report-cards` all answer **404**. A teacher also has no grading permission anywhere (the capability list has no grading capability), so none was invented.

**What the frontend does now.** `utils/features.js` holds one flag per feature (`grades`, `assignments`, both `false`).
- The four pages (`pages/grades/GradesPage.jsx`, `GradeEntryPage.jsx`, `MyGradesPage.jsx`, `pages/teacher/AssignmentsPage.jsx`) keep their route, their title and their role guard, and render `components/feature/FeatureUnavailable.jsx`: the page header, a "Not available yet" card saying why, and a button back to the dashboard. No table, no zero, no form, no save button, no sample data.
- The sidebar entries (`navConfig.js`, through `whenAvailable`) are left out while the flag is off: Grades (admin), Grades (student/parent), Assignments and Grade entry (teacher).
- Route guards are unchanged: only a teacher reaches `/app/assignments` and `/app/grade-entry`, only an administrator `/app/grades`, only a student/parent `/app/my-grades` (any other role is sent to the dashboard). A student therefore sees no grade-entry control.
- To connect later: build the pages on the new API, set the flag to `true` — the sidebar entry returns by itself. The original sample-database versions of the four pages (tables, report card, grade-entry grid, assignment form) are in git history: `git show HEAD:src/pages/grades/GradesPage.jsx` (likewise `GradeEntryPage.jsx`, `MyGradesPage.jsx`, `src/pages/teacher/AssignmentsPage.jsx`, `src/components/grades/ReportCard.jsx`, `src/components/resource/ResourcePage.jsx`, `src/utils/grades.js`).

## 2. People history — connected

`GET /api/users/audit` (user-service `UserAuditController`, shared `AbstractAuditController`): **OWNER and ORG_ADMIN only** (everyone else 403, verified live), tenant-scoped by the token's organization, params `entity`, `entityId`, `page` (0-based), `size`; answer `{ items: [{ id, organizationId, actorUserId, actorRole, action, entityType, entityId, summary, reason, at }], total, page, size }`, newest first.

`pages/people/UsersPage.jsx` has a **People / History** tab bar for owners and administrators only (branch manager and front desk never see it, and no audit request is made for them). The History tab is the existing `AuditTrail` component with `listUserAudit`: server pagination (15 a page), the "kind of record" filter (`User`, `ImportJob`), loading skeleton, empty state ("Nothing recorded yet"), error state with retry.

Limits, stated rather than hidden:
- The audit stores **no names**: people appear as role + number (`Administrator #15`, `User #2296`); the summary text is the server's own (it contains the target's name for created/updated/deactivated accounts, never for imports' rows).
- No branch dimension: the trail is school-wide (the backend does not filter it by branch), and only whole-school roles can read it anyway.
- `at` is UTC with no offset (the shared `JdbcAuditQuery`), so it is marked as UTC with `utcStamps` in the four tenant audit wrappers (`listUserAudit`, `listAcademicAudit`, `listSessionAudit`, `listFinanceAudit`; the organization one already did). Before, every audit trail and the dashboard's "Recent activity" read an hour out at UTC+1 ("1 hour ago" for something 5 minutes old).

## 3. Bulk import — real status and result

**The backend workflow** (`UserImportController`, `ImportService`, `ImportCommitter`; admin-only, tenant-scoped):
1. `POST /api/users/imports?type=STAFF|PARENT|STUDENT` (multipart `file`) → **201** preview `{ jobId, type, filename, status: "PREVIEWED", counts: { total, valid, invalid, duplicate }, rows: [{ rowNumber, status VALID|INVALID|DUPLICATE, values, errors }] }`. Nothing is written to the domain.
2. `POST /api/users/imports/{jobId}/confirm` → **200** `{ jobId, status: "COMMITTED", created, skipped, message }`, all valid rows in one transaction; **409** if the job was already processed; **400** (job marked FAILED, everything rolled back) on an unexpected error.
3. `GET /api/users/imports/{jobId}` → the preview shape with the job's current `status`: `PREVIEWED`, `COMMITTED`, `FAILED` or `EXPIRED` (rows are dropped once it is no longer PREVIEWED). `GET /api/users/imports?page&size` → history `{ content: [{ jobId, type, filename, status, totalRows, validRows, createdRows, uploadedBy, createdAt, committedAt }], page, size, totalElements, totalPages }`.

**The import is synchronous**: there is no background job, no "processing" state, no progress figure. So there is nothing to poll, and none is done. (The backend's `docs/IMPORT.md` still says only STAFF is supported; the code supports STAFF, PARENT and STUDENT, and the screen offers all three.)

**What `components/people/ImportModal.jsx` does now:**
- Success is shown **only** from the confirm answer (`status === "COMMITTED"` with its `created` / `skipped`); any other status is shown as "not completed" with the server's message.
- A second click while an upload or a confirm is in flight is ignored (ref guard); the confirm button is hidden once the server has closed the job.
- When a confirm **fails** (lost reply, 409, 400, 5xx), the dialog asks the server **once** what became of the job (`getImport`, new in `api/users.js`) instead of guessing: `COMMITTED` → "N created, M skipped" (N from the history entry's `createdRows`) or "already completed" when the history cannot be read; `FAILED` → the server's message and "nothing was created"; `EXPIRED` → "preview expired, upload again"; no answer at all → "we could not find out whether it went through, look at the People list" (and the confirm stays available, since the server refuses a second confirm with 409). No polling anywhere.
- Upload errors (400 bad file, 403, size) show the server's message, as before.

**Not surfaced:** the import history list (`listImports`) is only used to read `createdRows` after a failed confirm; there is no "past imports" screen (not requested). Past imports do show in People history (`ImportJob`) and in the dashboard's recent activity.

## 4. Academic year — real current year

`GET /api/academic-years/current` (course-service `StructureController`): any signed-in role; **200** `{ id, name, startDate, endDate, status: "ACTIVE", terms, openTerms }`, **404** when the school has no ACTIVE year (verified live for all 7 school roles: 200).

Where the frontend needs "the" year, and what it does:
| Screen | Before | Now |
|---|---|---|
| School dashboard (`useSchoolDashboard`) | already the real current year; 404 → "No active academic year" | unchanged |
| Classes page (`ClassesPage`) | the ACTIVE year **or `years[0]` (the newest year) when none is active** | the server's current year; with none active **nothing is chosen** — selector says "Choose a year", the list is replaced by "No academic year is running", "Add class" is disabled; manual selection works as before; a failed lookup shows an error with retry (manual selection still possible) |
| Class detail, transfer, student placements | the class's / placement's **own** year | unchanged (correct: they are about that record's year, not "the current one") |
| School structure → Academic years | lists every year with the server's own status badge; no default year | unchanged |
| Timetable, scheduling, courses, enrolments | do not use an academic year at all | unchanged |

No business rule was changed (activating/closing years is still the server's).

## 5. Sample-data dependencies

The four pages above were the **last** consumers of the in-memory sample database. Removed from the running app: its provider (`DataProvider` in `main.jsx`) — the app no longer builds the fake school at start-up. Left, still unreferenced, awaiting your decision (the delete command was refused by the tool's permission check, so nothing was deleted): `components/resource/ResourcePage.jsx`, `components/grades/ReportCard.jsx`, `utils/grades.js`, `hooks/useCollection.js`, `hooks/useData.js`, `context/DataContext.jsx`, `data/mock/{index,generate,names,random,plans}.js` — a closed cluster that only imports itself (grep-verified, nothing live imports any of them; Vite does not bundle them). **Kept on purpose:** `data/mock/schools.js` and `data/mock/publicSchools.js` (the `VITE_USE_MOCK` public-site fixtures used by `api/schools.js`) and `data/images.js` (landing page photos).

## 6. Also fixed on the way

- `UsersPage.jsx`: `const isOwner = isOwner(me)` (left over from the Phase 2 permission refactor) read the variable before it existed and **crashed the whole People page for every role**; renamed the local to `owner`.
- `AuditTrail` takes a `filterPlaceholder` (the box showed the course-service example `SchoolClass`; People history shows `User`).

## 7. Tests (2026-10-09, real backend through the gateway, demo school)

| Check | Result |
|---|---|
| `GET /api/users/audit`, `/api/users/imports`, `/imports/{id}` as owner / org admin / branch manager / front desk / teacher / parent / student | 200 / 200 / **403 ×5** (requires OWNER or ORG_ADMIN) |
| `GET /api/academic-years/current`, all 7 roles | 200 for each |
| Grades / assignments endpoints | 404 (do not exist) |
| Owner: People → History | real entries, same first record as the API; page 2 (`page=1`) and filter `entity=ImportJob` request and render correctly; nothing recorded → empty state |
| Front desk: People | only Student/Parent tabs, no History tab, no Import button, no audit request |
| Real import: upload of a file with 1 duplicate + 2 invalid rows | preview 201, reasons from the server, "Import 0" disabled; then (API) confirm → `COMMITTED, created 0, skipped 3`; second confirm → **409** "already processed"; `GET` job → COMMITTED; history shows it. No account was created. |
| Import dialog failure paths (fetch stub in the browser pane only; nothing real created): lost reply + job COMMITTED; 400 + FAILED; 409 + COMMITTED; lost reply + server unreachable; normal 200 | all as described in §3; exactly one confirm per run even with a double click, at most one job lookup and one history lookup, no polling |
| Classes: owner | starts on 2026-2027 (Active) from `/current`, `classes?academicYearId=1` |
| Classes with `/current` stubbed to 404 | "Choose a year", nothing auto-selected, no classes request, "Add class" disabled; picking 2026-2027 manually loads its 4 classes |
| Teacher / parent / student / owner direct URLs | unavailable page with no controls; teacher on `/app/grades` and parent on `/app/users` are redirected to the dashboard; sidebars show none of the four entries |
| Dashboards (owner, teacher, parent) after the provider removal | load with their real figures; "Recent activity" now shows the import events "5 minutes ago" |
| `npm run build` | passes |

**Not verified:** a real confirm that creates accounts (it would write test people into the demo school; the create path is the same `createUser` as "New person", verified in earlier phases) and a real FAILED/EXPIRED job (cannot be produced without corrupting data or waiting 24 h; covered by the stubbed answers above); the platform-operator console after this phase (nothing in it changed); Arabic/French rendering of the new strings was checked by key coverage only, not by eye.
