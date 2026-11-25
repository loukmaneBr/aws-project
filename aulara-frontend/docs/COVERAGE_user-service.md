# Coverage: user-service (8081) — API → Frontend

**Generated:** 2026-09-30. **Method:** `GET http://localhost:8081/v3/api-docs` (36 endpoints; 7 are `/internal/**` and skipped per instructions, leaving 29 `/api/**` endpoints), cross-referenced against `docs/API_PERMISSIONS.md` for who's allowed to call each one, then every `src/api/*.js` file and every page/component that imports from them, read in full. No backend changes were made to produce this; nothing below has been fixed yet.

**Backend stack:** live and healthy (`docker ps`), including this session's Phase L changes (§14 of API_PERMISSIONS.md) — the capability catalog was live-verified during this check to confirm `MANAGE_ROOMS`/`MANAGE_USERS` are excluded (see the capability-editor section below).

---

## 1. Coverage table

| Method | Path | Who can call it | `api/*.js` function | Screen(s) | Gated correctly? | Status |
|---|---|---|---|---|---|---|
| POST | /api/users/login | Public | `login` (`api/auth.js`) | `LoginPage.jsx` | n/a (public) | DONE |
| POST | /api/users/refresh | Own refresh-token family | `refresh` (`api/auth.js`) | `AuthContext.jsx` (silent, pre-expiry + on 401) | n/a | DONE |
| POST | /api/users/logout | Any logged-in | `logout` (`api/auth.js`) | `AuthContext.jsx` (`logout()`, called from nav/header sign-out) | n/a | DONE |
| POST | /api/users/me/password | Any logged-in (self) | `changeMyPassword` (`api/auth.js`) | `PersonalSettings.jsx` → `ProfileTab` | self-only by construction (no id param) | DONE |
| POST | /api/users/forgot-password | Public | `forgotPassword` (`api/auth.js`) | `ForgotPasswordPage.jsx` | n/a (public) | DONE |
| POST | /api/users/reset-password | Public | `resetPassword` (`api/auth.js`) | `ResetPasswordPage.jsx` (`/reset?token=…`, also `/reset-password`) | n/a (public) | DONE *(was MISSING; built 2026-10-08)* |
| GET | /api/users/me | Any logged-in | `getMe` (`api/auth.js`) | `AuthContext.jsx` (`loadProfile`) — feeds `user.capabilities`/`user.branchIds` used for gating app-wide | n/a | DONE |
| PATCH | /api/users/me | Any logged-in (self) | `updateMyProfile` (`api/auth.js`) | `PersonalSettings.jsx` → `ProfileTab` | self-only | DONE |
| POST | /api/users | OWNER (for OWNER/ORG_ADMIN); OWNER/ORG_ADMIN (other roles) | `createUser` (`api/users.js`) | `UserFormModal.jsx` (via `UsersPage.jsx`) | client mirrors server: `creatable` role list in `UserFormModal` is `BY_OWNER` vs `BY_ADMIN` depending on `me.apiRole` | DONE |
| PATCH | /api/users/{id} | OWNER/ORG_ADMIN, OWNER-only if target is OWNER/ORG_ADMIN | `updateUser` (`api/users.js`) | `UserFormModal.jsx` | `UsersPage.mayManage(row)` hides Edit for an OWNER/ORG_ADMIN target unless `me` is OWNER | DONE |
| PATCH | /api/users/{id}/capabilities | Same rule | `setCapabilities` (`api/users.js`) | `UserFormModal.jsx` (edit path only) | same `mayManage` gate | DONE |
| DELETE | /api/users/{id} | Same rule; last active OWNER protected server-side | `deactivateUser` (`api/users.js`) | `UsersPage.jsx` (row action + confirm dialog) | same `mayManage` gate | DONE |
| POST | /api/users/{id}/reactivate | Same rule | `reactivateUser` (`api/users.js`) | `UsersPage.jsx` | same `mayManage` gate | DONE |
| GET | /api/users | OWNER/ORG_ADMIN only | `searchUsers` (`api/users.js`) | `UsersPage.jsx`; `GuardianPicker.jsx` (parent search, nested inside admin-only `UserFormModal`); `FeesPage.jsx`/`ClassDetailPage.jsx`/`TimetablePage.jsx` (admin branch of their search) | route-level: `/app/users`\`/students`\`/teachers` require `apiRoles: ['OWNER','ORG_ADMIN']`; the other 3 screens branch on `isOwnerOrAdmin` before calling it | DONE |
| GET | /api/users/capabilities/catalog | OWNER/ORG_ADMIN only | `getCapabilityCatalog` (`api/users.js`) | `UserFormModal.jsx` | only fetched inside the admin-only modal | DONE |
| GET | /api/users/{id}/detail | OWNER/ORG_ADMIN only | `getUserDetail` (`api/users.js`) | `UserFormModal.jsx`; `FeesPage.jsx` (`StudentBalance`, gated `isOwnerOrAdmin ? getUserDetail(...) : null`) | correctly admin-gated in both callers | DONE |
| PUT | /api/users/students/{studentId}/guardians | OWNER/ORG_ADMIN only | `replaceGuardians` (`api/users.js`) | `UserFormModal.jsx` (edit path, minor students) | admin-only modal; client also blocks submitting an empty guardian list (mirrors the server's `minItems: 1`) | DONE |
| GET | /api/users/students/{studentId}/guardians | OWNER/ORG_ADMIN only | — | — | N/A — `GET .../detail` already returns `guardians[]` embedded, so nothing needs this standalone read | N/A |
| GET | /api/users/stats | OWNER/ORG_ADMIN only | `getUserStats` (`api/users.js`) — **defined, never called** | none | — | **MISSING** (dashboard uses mock data instead — see §3) |
| GET | /api/users/audit | OWNER/ORG_ADMIN only | — | — | — | **MISSING** |
| POST | /api/users/imports | OWNER/ORG_ADMIN only | `previewImport` (`api/users.js`) | `ImportModal.jsx` | admin-only modal (reached only from `UsersPage`) | DONE |
| GET | /api/users/imports/{jobId} | OWNER/ORG_ADMIN only (cross-org 404) | — | — | — | **MISSING** (low impact, see §4) |
| POST | /api/users/imports/{jobId}/confirm | OWNER/ORG_ADMIN only | `confirmImport` (`api/users.js`) | `ImportModal.jsx` | same | DONE |
| GET | /api/users/imports | OWNER/ORG_ADMIN only | `listImports` (`api/users.js`) — **defined, never called** | none | — | **MISSING** (no import-history view) |
| GET | /api/users/{id} | Gateway: admin-level or self; headerless: unrestricted | — | — | N/A — `GET .../detail` supersedes it for the only caller (OWNER/ORG_ADMIN) with a UI reason to look someone up | N/A |
| GET | /api/users/ids | Gateway: admin-level only; headerless: unrestricted | — | — | N/A — `searchDirectory`/`searchUsers` already cover every current picker use case | N/A |
| GET | /api/users/parents/{parentId}/children | Gateway: admin-level or self (=parentId); headerless: unrestricted | — | — | — | **MISSING**, but expected — no PARENT-role screens exist yet (matches the standing master-task plan, Roles 4–9 not started) |
| GET | /api/users/students/{studentId}/parent | Gateway: admin-level only; headerless: unrestricted | — | — | N/A — this is a notification-fan-out helper (per its own doc comment in `API_PERMISSIONS.md`), not meant for a dedicated screen | N/A |
| GET | /api/users/directory | OWNER/ORG_ADMIN, or holder of `RECORD_PAYMENT`/`MANAGE_ENROLLMENTS`/`MANAGE_SESSIONS`/`VIEW_FINANCE` | `searchDirectory` (`api/users.js`) | `FeesPage.jsx`, `ClassDetailPage.jsx`, `TimetablePage.jsx` | each screen checks its own relevant capability before falling back to it (see §2) | DONE |

**Totals:** 29 `/api/**` endpoints (+ 7 `/internal/**` skipped). **18 DONE, 5 MISSING (1 high-impact, 4 low/expected), 6 N/A** (served by another endpoint already wired, or not yet relevant to any built screen). **Zero WRONG GATE, zero SHAPE MISMATCH** on anything actually wired — see §2.

---

## 2. Request/response shape check

Every wired endpoint's request body and response shape was compared field-by-field against the OpenAPI schema. All match exactly:

- `login`: sends `{email, password, organizationSlug}` = `LoginRequest`. Response `{token, refreshToken, role, userId, expiresInSeconds}` = `AuthResponse` — consumed correctly (`AuthContext.toSession`).
- `forgotPassword`: sends `{slug, email}` = `ForgotPasswordRequest` (note the deliberate `schoolSlug` → `slug` rename in `api/auth.js`, correct).
- `changeMyPassword`: sends `{currentPassword, newPassword, refreshToken}` = `ChangePasswordRequest`; the form's own validation (`next.length < 8`) matches the schema's `minLength: 8` on `newPassword`.
- `updateMyProfile`: sends `{name, phone}` = `UpdateOwnProfileRequest`.
- `createUser`: body assembled in `UserFormModal` matches `AdminCreateUserRequest` field-for-field (`name, role, email?, password?, phone?, studentType?, dateOfBirth?, subjectArea?, guardianUserIds?, branchIds?, capabilityPreset?, capabilities?`). Role and student-type enums match exactly.
- `updateUser`: sends a subset of `{name, email, phone, subjectArea, dateOfBirth, branchIds}` = `UpdateUserRequest` exactly. The form correctly disables `role` and `studentType` when editing — the schema has no fields for either, so the backend couldn't accept a change to them anyway.
- `setCapabilities`: sends `{capabilities}` = `UpdateCapabilitiesRequest` (required array, matches).
- `replaceGuardians`: sends `{guardianUserIds}` = `UpdateGuardiansRequest`; client-side validation (`guardians.length === 0` blocks submit for a minor) mirrors the schema's `minItems: 1`, both at create time and edit time.
- `searchUsers`/`searchDirectory`: both return `PageResponse`-shaped `{content, page, size, totalElements, totalPages}`, consumed identically by every caller (`page.content`).
- `previewImport`/`confirmImport`: response shapes (`ImportPreviewResponse{jobId,type,filename,status,counts,rows[]}`, `ImportResultResponse{jobId,status,created,skipped,message}`) match what `ImportModal.jsx` reads (`preview.counts`, `preview.rows[].{rowNumber,status,values,errors}`, `result.created`, `result.skipped`) exactly.

**One drift risk, not a live bug:** `UserFormModal`'s create-time preset dropdown hardcodes `['RECEPTION', 'FINANCE', 'BRANCH_LEAD']` instead of reading `catalog.presets` (which it already fetches and correctly uses for the *edit*-time preset buttons). Today these lists agree — live-checked, §5 — but if a preset is ever added, renamed or retired server-side, the create form's dropdown silently goes stale while the edit form's buttons update automatically. See fix list.

**Capability editor, live-verified:** `GET /api/users/capabilities/catalog` was hit directly against the running stack during this check:
```
capabilities: RECORD_PAYMENT, VIEW_FINANCE, MARK_ATTENDANCE, MANAGE_SESSIONS, MANAGE_SCHEDULE_TEMPLATES,
               DECIDE_CHANGE_REQUESTS, MANAGE_ENROLLMENTS, MANAGE_COURSES, RUN_REPORTS, MANAGE_SUBSCRIPTIONS
```
`MANAGE_ROOMS` and `MANAGE_USERS` are absent, exactly as required — the capability editor (`UserFormModal`'s checkbox grid) renders directly off this list, so neither can appear no matter who's editing whom.

**Create-user `capabilities: []` check:** confirmed in `UserFormModal`'s submit handler — `capabilities: []` is sent **only** when the admin explicitly picks "Nothing beyond reading" (the frontend-only `NONE` sentinel). If the admin never touches the preset dropdown, the create request omits both `capabilities` and `capabilityPreset` entirely, letting the server apply its own role default (RECEPTION for STAFF, BRANCH_LEAD for BRANCH_MANAGER). Correct, matches the requirement.

---

## 3. Per role: should vs. does

| Role | Should be able to (per `API_PERMISSIONS.md`) | UI offers |
|---|---|---|
| **OWNER** | Everything ORG_ADMIN can, plus create/edit/deactivate/reactivate OWNER & ORG_ADMIN accounts, edit their capabilities (n/a — admins hold everything implicitly, not delegated) | Full `UsersPage` access; `UserFormModal`'s role list (`BY_OWNER`) includes OWNER/ORG_ADMIN; `mayManage` allows touching any row. Matches. |
| **ORG_ADMIN** | Same as OWNER for BRANCH_MANAGER/STAFF/TEACHER/PARENT/STUDENT accounts; **cannot** touch OWNER/ORG_ADMIN accounts | Same `UsersPage`, but `mayManage` correctly hides row actions and blocks row-click-to-edit for OWNER/ORG_ADMIN targets; create-role list (`BY_ADMIN`) excludes OWNER/ORG_ADMIN. Matches. |
| **BRANCH_MANAGER** | No `/api/users/**` admin access at all (not admin-level); can use the directory (`RECORD_PAYMENT`/`MANAGE_ENROLLMENTS`/`MANAGE_SESSIONS`/`VIEW_FINANCE`, per the house `BRANCH_LEAD` preset) to find a student/teacher by name; can edit own name/phone/password | No `/app/users` access (route-gated to OWNER/ORG_ADMIN only — correct, BRANCH_MANAGER is excluded from `apiRoles`). Directory search works everywhere it's wired (Fees/ClassDetail/Timetable), gated on the right capabilities. Own-profile settings work. Matches. |
| **STAFF** | Same shape as BRANCH_MANAGER — directory access depends on granted capabilities (house default `RECEPTION`: `RECORD_PAYMENT`, `MANAGE_ENROLLMENTS`, `MANAGE_SUBSCRIPTIONS`, not `VIEW_FINANCE`/`MANAGE_SESSIONS`) | Same as BRANCH_MANAGER above. A RECEPTION-preset STAFF account gets the directory via `MANAGE_ENROLLMENTS` (Fees search) but is correctly refused `VIEW_FINANCE`-gated balance data (`FeesPage`'s `canView` check). Matches. |
| **TEACHER** | Own profile (name/phone/password); nothing else in this service | Settings page works; no `/app/users` access (excluded from `apiRoles`); not in any directory-consuming screen's capability list (teachers aren't STAFF/BRANCH_MANAGER so `user.capabilities` is empty for them — moot). Matches. |
| **PARENT** | Own profile; `GET /api/users/parents/{parentId}/children` for their own children (self-check — `parentId` must equal their own id) | Own profile works. **No screen reads their children via this endpoint at all** — expected per the master task plan (PARENT-role screens are a later phase), not a surprise here, but noted as a real gap in §1/§4 for whenever that phase starts. |
| **STUDENT** | Own profile only (adult students only — minors never log in) | Own profile works. Matches; nothing else in this service applies to STUDENT. |
| **PUBLIC** | login, refresh, forgot-password (all rate-limited, no identity) | All three wired, all correctly called with `auth: false` in `api/auth.js` so no stale bearer token is attached. Matches. |

---

## 4. Fix list, ordered by importance

1. **FIXED 2026-10-08 — Password reset had no landing page.** (Kept for the record.) `ForgotPasswordPage.jsx` sends the reset email (`POST /api/users/forgot-password`, confirmed wired), but the link inside that email has nowhere to go: `POST /api/users/reset-password` has no `api/*.js` wrapper and no page consumes it (the component's own comment says so: *"The link itself points to a reset page that is not built yet"*). A user who forgets their password today has **no way back in** — there is no admin-side "set a new password for this user" action either (`UpdateUserRequest` has no password field, and `UserFormModal` only ever shows a password input at *create* time). This is the one gap in this service with a real user-facing consequence today.
2. **FIXED 2026-10-09 — dashboard head-counts now come from `GET /api/users/stats` (see DASHBOARD_METRICS.md).** (Kept for the record.) `SchoolAdminDashboard.jsx` computes student/teacher counts from the local mock database (`useCollection('students')` etc.), never from the API. `getUserStats` exists in `api/users.js` and is never imported. An OWNER/ORG_ADMIN looking at their own dashboard today sees numbers that have nothing to do with their real school. (Known — this is exactly AD-46 from the master-task notes, "wire the real KPIs, retiring DashboardHome's mock data" — flagging it here because it's this endpoint specifically.)
3. **FIXED 2026-10-09 (Phase 5) — People now has a History tab (owner/admin only) on `GET /api/users/audit`; items 4 and 5 below are also handled (see `PHASE5_REMAINING_GAPS.md` §2–3).** (Kept for the record.) **No tenant audit trail UI anywhere.** `GET /api/users/audit` (and, by the same pattern, its four siblings in the other services) has zero frontend consumer. The only audit screen that exists (`pages/superadmin/AuditPage.jsx`) is the **platform** console's audit (`/api/platform/audit`, organization-service) — a different endpoint entirely. An OWNER/ORG_ADMIN has no way to see who deactivated an account, changed someone's capabilities, or reset a password, even though the backend fully supports it. Worth a small "Activity" tab on the People page before this grows into five separate audit screens.
4. **PARTLY FIXED 2026-10-09 — `listImports` is now read after a failed confirm (for the created count); there is still no "past imports" screen (past imports do appear in People history).** **Import history isn't shown.** `GET /api/users/imports` (`listImports`) is wired in `api/users.js` but never called — there's no way to review past bulk-import runs (who imported what, when, how many rows) without re-running one. Low impact; the upload→preview→confirm flow itself works fully.
5. **FIXED 2026-10-09 — `getImport` exists and the import dialog asks the job's real status after a failed confirm.** **Import-preview re-fetch is unreachable.** `GET /api/users/imports/{jobId}` has no wrapper at all. Low impact given the current UX (the preview lives in the modal's own React state, not the URL, so nothing currently needs to re-fetch it by id) — only matters if a "resume this import" flow is ever wanted.
6. **`UserFormModal`'s create-time preset list is hardcoded, not read from the catalog.** Cosmetic/maintainability only — today it matches `GET /api/users/capabilities/catalog`'s `presets` exactly (live-verified), but the edit-time UI already reads the catalog correctly, so the create-time dropdown is the odd one out. Fix by reusing `catalog?.presets` there too.
7. **Parent self-service (`GET /api/users/parents/{parentId}/children`) has no screen** — expected at this stage per the master plan (PARENT role hasn't been built yet), not a regression. Listed here only so it's not forgotten when that phase starts.

Nothing here is fixed. Waiting for your go-ahead on which of these (if any) to act on, and in what order.

## 7. Current user, roles and capabilities (Phase 2, 2026-10-08)

**What the backend gives the frontend.** `GET /api/users/me` → `UserDetailResponse`: `id, name, email, phone, role, status` plus the role's own profile (`studentType/dateOfBirth/guardians` for a student, `subjectArea` for a teacher, `children` for a parent) and, for BRANCH_MANAGER / STAFF / TEACHER only, `branchIds` (empty = whole school) and `capabilities` (empty = nothing delegated). The school is the access token's `org` claim; its record is `GET /api/organization` (any school role; name, slug, status, publicCity, theme, brandColor, logoUrl, branches…). The token also carries `role`, `branches`, `capabilities`. **OWNER and ORG_ADMIN hold every capability implicitly** (`Capability`/`CurrentUser` in aulara-common), which is why their `capabilities` is empty; the platform operator has only its own token (no `/me`). There is no endpoint to switch branches, so the UI has none.

**How the frontend uses it now.** `AuthContext.toUser()` builds the user from `/me` + the token only (no sample accounts, no default school, no default role). `utils/permissions.js` is the single place that decides what to show (`isAdminLevel`, `isOwner`, `hasCapability`, `isBranchScoped`), mirroring the backend rule above; every page asks it instead of testing roles or capability lists itself. `TenantContext` loads the real school record (with loading/error state) and exposes `branchScope` (the branches a scoped person was assigned, from the school's branch list); the sidebar shows the school's logo and name with the person's branch(es) — or the city for someone with the whole school — and the Settings profile shows role, school and branches. The shell reloads the school record after a Settings or Branches save. Currency is not a school field in the backend (it sits on each charge, balance and summary), so `hooks/useSchoolCurrency` reads it from the first of those the person may see; with none, amounts show without a currency.

**Removed:** the sample-account matching in `AuthContext`, the sample school record and Super-Admin "view as school" switcher (`SchoolSwitcher`, `selectSchool`), `data/accounts.js`, the frontend-invented permission matrix (`viewStudents`, `enterGrades`… in `utils/permissions.js` and the sample database), the sample-only `currency` of the school.

**Tested live (2026-10-08):** OWNER, ORG_ADMIN, a branch-limited front desk (real UI login), a front desk and a branch manager without `MANAGE_COURSES` (button absent; `POST /api/courses` → 403 "requires capability MANAGE_COURSES"), teacher, parent, student, platform operator; expired session + bad refresh token, and a forged access token → both end at the login page with the session cleared. Known limit: a person's capabilities reach their token only at the next refresh (up to an hour), so `/me` can briefly list a capability the server will still refuse.
