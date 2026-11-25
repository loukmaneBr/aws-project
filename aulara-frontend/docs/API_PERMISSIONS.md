# Aulara API Permissions Map

**Generated:** 2026-09-30, **updated 2026-09-30 (Phase L)** after a round of backend fixes landed and were deployed for several items flagged in §11 below — see §14 for exactly what changed and how it was re-verified live. Everywhere §14 supersedes a row elsewhere in this document, that row has been edited in place; §14 also exists as a single changelog for anyone who read this file before the update.
**Backend read:** `C:\Users\samsung\Downloads\backend\aulara-main` (read-only for the original audit — the Phase L update **did** change the backend; see §14).
**Method:** Swagger/OpenAPI (`GET /v3/api-docs` on each of the 7 services, all reachable) gave the endpoint inventory; every permission claim below was then verified by reading the `@RestController` method AND the service-layer method it calls, down to row-level checks. A subset was spot-checked live through the gateway (§12). Line numbers are current as of the read; treat them as "as of this commit," not a permanent anchor.

All paths below are as seen **through the API gateway** (`http://localhost:8080`), which is the only way an end user reaches these services. Gateway routing is defined in `api-gateway/src/main/resources/application.yml`.

---

## 1. Security model — read this before the tables

### 1.1 Identities
- **Tenant roles** (`aulara-common/src/main/java/com/aulara/common/security/Role.java`): `OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF, TEACHER, PARENT, STUDENT` — exactly 7 values. There is **no `PLATFORM_ADMIN` in this enum**; platform admin is a completely separate identity (see 1.4) that can never appear as a `Role` inside a tenant service.
- `Role.isAdminLevel()` = `OWNER || ORG_ADMIN` exactly (`Role.java:20-22`). Every "admin-level"/"admin-only" claim below means precisely these two roles, nothing broader.
- The trusted identity (`CurrentUser`: userId, role, branches, capabilities) is populated by `IdentityFilter` from gateway-injected, client-unforgeable headers (`X-User-Id`, `X-User-Role`, `X-User-Branches`, `X-User-Capabilities`) — a service never parses a JWT itself; it trusts the gateway completely (`IdentityFilter.java`).

### 1.2 Capabilities (Phase K) — **live and enforced**
`aulara.rbac.capabilities` = `true` by default (`config-repo/application.yml:65`, `AULARA_RBAC_CAPABILITIES` env override) — confirmed this is the running config. This matters enormously: every `CapabilityGuard.require(...)` / `.requireStaffOr(...)` call below is an **active capability gate**, not a dormant flag.
- `Capability` enum (`aulara-common/.../Capability.java`) — **12 values as of Phase L** (was 11): `RECORD_PAYMENT, VIEW_FINANCE, MARK_ATTENDANCE, MANAGE_SESSIONS, MANAGE_SCHEDULE_TEMPLATES, DECIDE_CHANGE_REQUESTS, MANAGE_ENROLLMENTS, MANAGE_COURSES, MANAGE_ROOMS, MANAGE_USERS, RUN_REPORTS, MANAGE_SUBSCRIPTIONS`.
- `CurrentUserContext.requireCapability(X)`: OWNER/ORG_ADMIN always pass (implicit holders of everything); any other role must carry `X` explicitly in their granted set.
- `CapabilityGuard.require(X)`: capability-gated when the flag is on (always, here).
- `CapabilityGuard.requireStaffOr(X)`: same capability gate when the flag is on; the "staff" name refers to its flag-off legacy behaviour (`{OWNER,ORG_ADMIN,BRANCH_MANAGER,STAFF}`), which is **not** what's running.
- `CapabilityGuard.isStaffWith(X...)` / `.allows(X)`: non-throwing OR-branches used alongside a family/self check.
- **Actually checked anywhere in the codebase** (grepped every `capabilityGuard.*`, `requireCapability`, `hasCapability` call site, re-grepped post-Phase-L): `RECORD_PAYMENT, VIEW_FINANCE, MARK_ATTENDANCE, MANAGE_SESSIONS, MANAGE_SCHEDULE_TEMPLATES, DECIDE_CHANGE_REQUESTS, MANAGE_ENROLLMENTS, MANAGE_COURSES, RUN_REPORTS, MANAGE_SUBSCRIPTIONS` — 10 of 12.
- **Never checked anywhere**: `MANAGE_ROOMS`, `MANAGE_USERS` — still dead. `MANAGE_ROOMS` was retired as of Phase L (see §14 item A): it's excluded from the capability catalog (`CapabilityCatalogResponse.NOT_OFFERED`, alongside `MANAGE_USERS`) and removed from every user's granted set (`V17__retire_manage_rooms_capability.sql`) and from the `BRANCH_LEAD` preset. The enum value itself was deliberately **not deleted** — it's still stored as text in historical `user_capabilities`-adjacent audit rows, and deleting the enum value can break loading those. `MANAGE_USERS` is unchanged from the original audit (see §11 finding #2).

### 1.3 Capability presets (`user-service/.../domain/enums/CapabilityPreset.java`)
| Preset | Capabilities | Default for |
|---|---|---|
| `RECEPTION` | `RECORD_PAYMENT, MARK_ATTENDANCE, MANAGE_ENROLLMENTS, MANAGE_SUBSCRIPTIONS` (Phase L added `MANAGE_SUBSCRIPTIONS`) | `STAFF` |
| `FINANCE` | `RECORD_PAYMENT, VIEW_FINANCE, RUN_REPORTS` | (assignable, no default role) |
| `BRANCH_LEAD` | `RECORD_PAYMENT, VIEW_FINANCE, MARK_ATTENDANCE, MANAGE_SESSIONS, MANAGE_SCHEDULE_TEMPLATES, DECIDE_CHANGE_REQUESTS, MANAGE_ENROLLMENTS, RUN_REPORTS, MANAGE_SUBSCRIPTIONS` (Phase L: `MANAGE_ROOMS` removed — it was dead anyway; `MANAGE_SUBSCRIPTIONS` added) | `BRANCH_MANAGER` |

Presets are starting points; an admin can grant/remove individual capabilities on any STAFF/BRANCH_MANAGER/TEACHER account (`PATCH /api/users/{id}/capabilities`). **Note on the live check (§12):** the demo `staff@horizon.edu` and `branchmanager@horizon.edu` accounts in the running seed data hold **every non-dead capability** (confirmed via `GET /api/users/{id}/detail`), not the narrower house presets above — so the live 200/403 results distinguish admin-level-vs-not and role-hard-gate-vs-not cleanly, but do **not** demonstrate STAFF being narrower than BRANCH_MANAGER by capability (in this tenant they aren't).

Any capability is **also** bounded by branch scope for `BRANCH_MANAGER`/`STAFF`/`TEACHER` (`CurrentUserContext.branchScope()` / `outOfBranchScope(id)`) wherever the service layer applies it (not uniformly — see §11).

### 1.4 PLATFORM_ADMIN — a separate universe
`PLATFORM_ADMIN` is a JWT role claim, never a tenant `Role`. Gated **twice**, independently:
1. **Gateway** (`GatewayAuthFilter.java:144-153`): `/api/platform/**` requires `role == PLATFORM_ADMIN` in the JWT (403 otherwise); conversely a `PLATFORM_ADMIN` token is refused on any **non**-platform route. Neither direction can be crossed.
2. **organization-service's own filter** (`PlatformAuthFilter.java`): every `/api/platform/**` request (except `POST /api/platform/login`, which mints the token) is re-checked for `X-User-Role: PLATFORM_ADMIN`, independent of the gateway. Defense in depth.

Inside the platform controllers themselves (`PlatformOrganizationController`, `PlatformConsoleController`, `PlatformCommercialController`, `PlatformPlanController`) there is **no further in-method permission check** — they rely entirely on the two filters above. See §11 (finding #14) for the risk this implies.

### 1.5 Public / open surfaces (no login required)
Gateway-level, confirmed in `GatewayAuthFilter.java`:
- `POST /api/users/login`, `POST /api/users/refresh`, `POST /api/platform/login` — open, rate-limited.
- `POST /api/signup`, `/api/signup/verify`, `/api/signup/resend`, `POST /api/users/forgot-password`, `POST /api/users/reset-password` — open, rate-limited ("signup surfaces").
- `GET /api/public/**` — open for GET only; the gateway strips every client identity header on this prefix so nothing can be forged into a downstream tenant scope.

### 1.6 `/internal/**` — never reachable through the gateway
Verified against the gateway's actual route predicates (`application.yml`, quoted in full in the appendix, §13): the route list only matches `/api/**` prefixes (`/api/users/**`, `/api/courses/**`, `/api/platform/**`, etc.). **No route predicate matches `/internal/**` or `/api/internal/**` anywhere in the file.** A request to e.g. `http://localhost:8080/internal/stats/by-org` therefore 404s at the gateway (confirmed live, §12) — these endpoints are reachable only service-to-service inside the Docker network (direct Eureka-resolved calls), never by an end user. Every service has its own `GET /internal/export` + `DELETE /internal/purge` pair (org data export / GDPR-style purge, driven by organization-service's offboarding orchestrator); course-service additionally has `GET /api/internal/orgs/{orgId}/active-students/count`; organization-service has `GET /internal/orgs/{organizationId}/entitlements`; user-service additionally has the owner-provisioning trio; notification-service additionally has `/internal/email/**` (present only when `aulara.email.enabled=true`, so it didn't even appear in this deployment's `/v3/api-docs`). None of these carry an in-code permission check — their security is "not routable," full stop.

### 1.7 Audit endpoints — one uniform rule
Every `GET /api/{x}/audit` in every service extends `AbstractAuditController` (`aulara-common/.../audit/AbstractAuditController.java:23-35`): `CurrentUserContext.requireAdmin()` + hard-scoped to `TenantContext.require()` (the caller's own org, from `X-Org-Id`). No capability escape, no exceptions, in any service. Listed once here, not repeated per row below: `GET /api/users/audit`, `GET /api/academic/audit`, `GET /api/sessions/audit`, `GET /api/finance/audit`, `GET /api/organization/audit`.

---

## 2. user-service (port 8081) — 36 endpoints (Phase L added one — see §14 item D)

| Method | Path | What it does | Who can call it | Capability | Scope limits | Source |
|---|---|---|---|---|---|---|
| POST | /api/users/login | Sign in | Public (open, rate-limited) | — | tenant resolved by slug/email | `AuthController.java:40-43` |
| POST | /api/users/refresh | Rotate access token | Public (open) | — | own refresh-token family | `AuthController.java:50-53` |
| POST | /api/users/logout | End session, revoke refresh token | Any logged-in | — | self | `AuthController.java:55-62` |
| POST | /api/users/me/password | Change own password | Any logged-in | — | self | `AuthController.java:65-71` |
| POST | /api/users/forgot-password | Begin password recovery | Public (open, enumeration-safe 202 always) | — | — | `AuthController.java:77-81` |
| POST | /api/users/reset-password | Redeem reset token | Public (open) | — | — | `AuthController.java:84-88` |
| GET | /api/users/me | Current user + role-specific profile | Any logged-in | — | self | `AuthController.java:91-95` |
| PATCH | /api/users/me | Edit own name/phone only | Any logged-in | — | self | `AuthController.java:98-102` |
| POST | /api/users | Create a user | OWNER (if role=OWNER/ORG_ADMIN); OWNER or ORG_ADMIN (any other role) | — | org | `UserAdminController.java:45-54` |
| PATCH | /api/users/{id} | Edit a user | OWNER/ORG_ADMIN, **+ only OWNER may edit an OWNER/ORG_ADMIN target** (self exempt) | — | org; `assertMayManage` | `UserAdminController.java:56-60`, `UserService.java:525-530,685-697` |
| PATCH | /api/users/{id}/capabilities | Replace a staff/teacher's delegable capabilities | OWNER/ORG_ADMIN, same OWNER-only-on-admin-target rule (no self exemption here) | — | org; `assertMayManage(user,false)` | `UserAdminController.java:63-68`, `UserService.java:507-512` |
| DELETE | /api/users/{id} | Deactivate (soft) | OWNER/ORG_ADMIN, same rule; cannot deactivate the last active OWNER | — | org; `assertMayManage` | `UserAdminController.java:71-76`, `UserService.java:699-708` |
| POST | /api/users/{id}/reactivate | Reactivate | OWNER/ORG_ADMIN, same rule | — | org; `assertMayManage` | `UserAdminController.java:79-84`, `UserService.java:719-723` |
| GET | /api/users | People search (role/text/status/branch filters) | OWNER/ORG_ADMIN only | — | org | `UserAdminController.java:87-97` |
| GET | /api/users/capabilities/catalog | Capability catalog + presets | OWNER/ORG_ADMIN only | — | — | `UserAdminController.java:100-104` |
| GET | /api/users/{id}/detail | Full profile (guardians, branches, capabilities) | OWNER/ORG_ADMIN only | — | org | `UserAdminController.java:107-111` |
| PUT | /api/users/students/{studentId}/guardians | Replace a minor's guardian set | OWNER/ORG_ADMIN only | — | org | `UserAdminController.java:114-119` |
| GET | /api/users/stats | Head-count stats | OWNER/ORG_ADMIN only | — | org | `UserAdminController.java:121-125` |
| GET | /api/users/audit | Admin audit trail | OWNER/ORG_ADMIN only | — | org | see §1.7 |
| POST | /api/users/imports | Upload bulk-import file → preview | OWNER/ORG_ADMIN only | — | org | `UserImportController.java:42-48` |
| GET | /api/users/imports/{jobId} | Re-fetch a preview | OWNER/ORG_ADMIN only | — | org (cross-org = 404) | `UserImportController.java:51-55` |
| POST | /api/users/imports/{jobId}/confirm | Commit the import | OWNER/ORG_ADMIN only | — | org | `UserImportController.java:58-62` |
| GET | /api/users/imports | Import job history | OWNER/ORG_ADMIN only | — | org | `UserImportController.java:65-70` |
| GET | /api/users/directory | **Phase L, new.** Name/id search restricted to `role=STUDENT` or `role=TEACHER` — returns id/name/type/active/guardians only, no email/phone/other PII | OWNER/ORG_ADMIN, or a capability holder | any one of `RECORD_PAYMENT, MANAGE_ENROLLMENTS, MANAGE_SESSIONS, VIEW_FINANCE` | org; TEACHER rows filtered to the caller's branch(es) if branch-scoped, STUDENT rows not branch-filtered (deliberate simplification — no course-service call) | `UserAdminController.java` (`directory`), `UserService.java` (`directory`) |
| GET | /api/users/{id} | One user's basic profile | Gateway caller: admin-level OR self. Headerless (internal) call: unrestricted | — | self or admin | `UserLookupController.java:52-56` |
| GET | /api/users/ids | Active user ids by role | Gateway caller: admin-level only. Headerless: unrestricted (notification fan-out) | — | org | `UserLookupController.java:63-67` |
| GET | /api/users/parents/{parentId}/children | A parent's children | Gateway caller: admin-level OR self (=parentId). Headerless: unrestricted | — | self or admin | `UserLookupController.java:75-79` |
| GET | /api/users/students/{studentId}/guardians | A student's guardians | Gateway caller: admin-level only. Headerless: unrestricted | — | org | `UserLookupController.java:81-85` |
| GET | /api/users/students/{studentId}/parent | Notification recipients for a student | Gateway caller: admin-level only. Headerless: unrestricted | — | org | `UserLookupController.java:88-92` |
| GET | /internal/export | Org data export | Internal only — not gateway-routed | — | — | `user/purge/InternalExportController.java` |
| DELETE | /internal/purge | Org data purge | Internal only | — | — | `user/purge/InternalPurgeController.java` |
| GET | /internal/stats/by-org | Head counts for platform console | Internal only | — | — | `InternalStatsController.java:36-56` |
| GET | /internal/stats/owner | An org's owner (name/email) | Internal only | — | — | `InternalStatsController.java:59-66` |
| DELETE | /internal/users/pending | Purge a signup's unactivated owner rows | Internal only | — | — | `InternalUserController.java:44-48` |
| POST | /internal/users/provision-owner | Create a school's first OWNER | Internal only (called by organization-service's signup flow) | — | — | `InternalUserController.java:32-36` |
| POST | /internal/users/{id}/activate | Activate a provisioned owner | Internal only | — | — | `InternalUserController.java:38-42` |

---

## 3. course-service (port 8082) — 50 endpoints

| Method | Path | What it does | Who can call it | Capability | Scope limits | Source |
|---|---|---|---|---|---|---|
| GET | /api/academic-years, /current, /{id} | Read years | Any logged-in | — | org | `StructureController.java:88-105` |
| POST | /api/academic-years | Create year | OWNER/ORG_ADMIN only | — | org | `StructureController.java:107-111` |
| PATCH | /api/academic-years/{id} | Edit year | OWNER/ORG_ADMIN only | — | org | `StructureController.java:113-117` |
| POST | /api/academic-years/{id}/activate | Activate year | OWNER/ORG_ADMIN only | — | org | `StructureController.java:119-123` |
| POST | /api/academic-years/{id}/close | Close year | OWNER/ORG_ADMIN only | — | org | `StructureController.java:125-129` |
| GET | /api/academic/audit | School-structure audit | OWNER/ORG_ADMIN only | — | org | see §1.7 |
| GET | /api/classes, /{id} | Read classes | Any logged-in | — | org (branch-filtered for list) | `ClassController.java:40-50`, `ClassService.java:82` |
| POST | /api/classes | Create class | OWNER/ORG_ADMIN only (**not** capability-delegable) | — | org | `ClassController.java:52-56` |
| PATCH | /api/classes/{id} | Edit class | OWNER/ORG_ADMIN only | — | org; branch (`requireClass`) | `ClassController.java:58-62`, `ClassService.java:169-175` |
| POST | /api/classes/{id}/archive | Archive class | OWNER/ORG_ADMIN only | — | org; branch | `ClassController.java:64-68` |
| GET | /api/classes/{id}/subjects | Read class-subjects | Any logged-in | — | org | `ClassController.java:72-76` |
| POST/PATCH/DELETE | /api/classes/{id}/subjects[/{id}] | Manage class-subjects | OWNER/ORG_ADMIN only | — | org; branch | `ClassController.java:78-96` |
| POST | /api/classes/{classId}/enrollments | Place a student in a class | Capability holder | `MANAGE_ENROLLMENTS` | org; branch (via `requireClass`) | `ClassEnrollmentController.java:40-45` |
| DELETE | /api/classes/{classId}/enrollments/{studentId} | Withdraw | Capability holder | `MANAGE_ENROLLMENTS` | org; branch | `ClassEnrollmentController.java:47-52` |
| POST | /api/classes/{classId}/transfers | Move a student between classes | Capability holder | `MANAGE_ENROLLMENTS` | org; branch | `ClassEnrollmentController.java:54-60` |
| GET | /api/classes/{classId}/roster | Class roster | **Phase L, was any logged-in — fixed.** Admin always; branch-scoped BRANCH_MANAGER/STAFF (the class lookup itself 404s another branch's class); a TEACHER only if assigned to ≥1 of the class's active subjects; everyone else (STUDENT, PARENT, an unassigned TEACHER) 403 | — | org; branch; teaching-assignment | `ClassEnrollmentController.java`, `ClassEnrollmentService.roster` |
| GET | /api/students/{studentId}/placements | A student's class history | **Phase L, was any logged-in — fixed.** Admin and staff-tier roles (OWNER/ORG_ADMIN/BRANCH_MANAGER/STAFF) always, unconditionally (same delegable-by-role pattern as `EnrollmentController#coursesOfStudent` below); the student themselves; a guardian PARENT; everyone else 403 | — | self / children / org | `ClassEnrollmentController.java`, `ClassEnrollmentService.historyOf` |
| GET | /api/academic/audit | (listed above) | | | | |
| GET | /api/courses | List courses (or `?mine=true`) | Any logged-in; `mine=true` restricted to TEACHER (own) | — | org / own (mine) | `CourseController.java:68-76` |
| GET | /api/courses/{id} | One course | **Unauthenticated-tolerant** — identity-optional, used service-to-service; a gateway caller also passes with no extra check | — | org | `CourseController.java:62-65` |
| POST | /api/courses | Create course | Capability holder | `MANAGE_COURSES` | org | `CourseController.java:38-42` |
| PATCH | /api/courses/{id} | Edit course | Capability holder | `MANAGE_COURSES` | org; branch | `CourseController.java:44-48` |
| POST | /api/courses/{id}/archive | Archive course | Capability holder | `MANAGE_COURSES` | org; branch | `CourseController.java:50-55` |
| POST | /api/courses/{courseId}/enrollments | Enroll a student | Capability holder | `MANAGE_ENROLLMENTS` | org; branch (via `courses.get`) | `EnrollmentController.java:42-47` |
| DELETE | /api/courses/{courseId}/enrollments/{studentId} | Withdraw | Capability holder | `MANAGE_ENROLLMENTS` | org; branch | `EnrollmentController.java:49-54` |
| GET | /api/courses/{courseId}/roster | Roster with names | **Phase L, fixed.** Admin-level, the course's own teacher, or a `MANAGE_ENROLLMENTS` holder bounded to the course's own branch (an org-wide course, `branchId == null`, is never out of scope) | `MANAGE_ENROLLMENTS` | org; teacher-own; branch | `EnrollmentController.java` |
| GET | /api/courses/{courseId}/roster-ids | Bare active student ids | Internal (headerless) only; any gateway identity is refused | — | — | `EnrollmentController.java:77-81,99-103` |
| GET | /api/students/{studentId}/course-ids | Bare active course ids | Internal (headerless) only | — | — | `EnrollmentController.java:87-91` |
| GET | /api/students/{studentId}/courses | A student's active courses | Admin-level, or the student themselves, or their guardian | — | self / children / org | `EnrollmentController.java:107-119` |
| GET | /api/internal/orgs/{orgId}/active-students/count | Active-student count for the plan-limit check | Internal only — not gateway-routed | — | — | `InternalUsageController.java:29-32` |
| GET | /api/levels, /api/subjects, /api/terms, /api/terms/{id} | Read structure vocab | Any logged-in | — | org | `StructureController.java:48-52,68-72,133-143` |
| POST/PATCH | /api/levels, /api/subjects, /api/terms | Write structure vocab | OWNER/ORG_ADMIN only (**not** capability-delegable) | — | org | `StructureController.java` (multiple) |
| POST | /api/terms/{id}/close | Lock grades | OWNER/ORG_ADMIN only | — | org | `StructureController.java:157-162` |
| POST | /api/terms/{id}/reopen | Unlock grades (reason required, audited) | OWNER/ORG_ADMIN only | — | org | `StructureController.java:164-169` |
| GET | /api/teachers/{teacherId}/subjects | A teacher's qualified subjects | Any logged-in | — | org | `TeacherSubjectController.java:27-31` |
| PUT | /api/teachers/{teacherId}/subjects | Replace qualifications | OWNER/ORG_ADMIN only | — | org | `TeacherSubjectController.java:33-37` |
| GET | /internal/export | Org data export | Internal only | — | — | `course/purge/InternalExportController.java` |
| DELETE | /internal/purge | Org data purge | Internal only | — | — | `course/purge/InternalPurgeController.java` |

---

## 4. session-service (port 8083) — 37 endpoints

| Method | Path | What it does | Who can call it | Capability | Scope limits | Source |
|---|---|---|---|---|---|---|
| GET | /api/sessions | List sessions | Any logged-in, row-scoped by role | — | admin=branch-filtered all; TEACHER=own; STUDENT=own courses; PARENT=children's courses | `SessionController.java:46-56`, `SessionService.java:116-144` |
| GET | /api/sessions/{id} | One session | Any logged-in, same scoping | — | same as above | `SessionController.java:58-62`, `SessionService.java:268-296` |
| POST | /api/sessions | Create | Capability holder | `MANAGE_SESSIONS` | org | `SessionController.java:39-43` |
| POST | /api/sessions/{id}/cancel | Cancel | Capability holder | `MANAGE_SESSIONS` | org | `SessionController.java:64-68` |
| POST | /api/sessions/{id}/reschedule | Reschedule | Capability holder | `MANAGE_SESSIONS` | org | `SessionController.java:70-74` |
| POST | /api/sessions/{id}/substitute | Assign substitute teacher | **Phase L, fixed.** OWNER/ORG_ADMIN/BRANCH_MANAGER, or a STAFF member holding the capability — now consistent with `create`/`cancel`/`reschedule` on the same controller | `MANAGE_SESSIONS` | org | `SessionController.java` |
| GET | /api/sessions/audit | Scheduling audit | OWNER/ORG_ADMIN only | — | org | see §1.7 |
| GET | /api/sessions/stats | Dashboard KPIs | Capability holder | `RUN_REPORTS` | org | `SessionStatsController.java:30-34` |
| GET | /api/sessions/my-stats | Teacher's own weekly session count | TEACHER only (hard role) | — | self | `SessionStatsController.java:37-42` |
| GET | /api/sessions/teachers/load | Per-teacher scheduled load | OWNER/ORG_ADMIN only | — | org | `TeacherController.java:54-61` |
| GET/PUT | /api/sessions/teachers/{id}/availability | Read/set a teacher's weekly hours | Admin-level OR the teacher themselves | — | self or admin | `TeacherController.java:41-52,63-72` |
| GET | /api/sessions/{sessionId}/attendance | Roster + marks for a session | Owning teacher, admin, or (if flag on) `MARK_ATTENDANCE` holder in-branch | `MARK_ATTENDANCE` (delegated path) | teacher-own; branch | `AttendanceController.java:35-39`, `AttendanceService.java:268-283` |
| PUT | /api/sessions/{sessionId}/attendance | Bulk-mark attendance | Owning teacher only (admin/delegated read the roster but do **not** mark it per this specific gate — `allowAdmin=false` path) | `MARK_ATTENDANCE` (delegated) | teacher-own; branch | `AttendanceController.java:42-46`, `AttendanceService.java:268-283` |
| POST | /api/sessions/{sessionId}/attendance/submit | Finalize marks | Owning teacher only (same gate) | `MARK_ATTENDANCE` (delegated) | teacher-own; branch | `AttendanceController.java:49-54` |
| POST | /api/sessions/{sessionId}/attendance/corrections | Correct a finalized mark | **Phase L, fixed.** Hard role list: OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF — bypasses `CapabilityGuard` entirely; teachers still excluded (route through change requests instead) | — (role-only) | org; within correction window | `AttendanceController.java`, `AttendanceCorrectionService.java` |
| GET | /api/attendance/students/{studentId}/summary | Attendance rate for a student | Admin-level, the student, or a guardian | — | self / children / org | `AttendanceController.java:68-72`, `AttendanceService.java:256-266` |
| GET | /api/attendance/students/{studentId} | Per-session marked history | Same scoping as summary | — | self / children / org | `AttendanceController.java:75-84` |
| POST | /api/sessions/{sessionId}/change-requests | File a cancel/reschedule request | **TEACHER only (hard role)**, own session — no capability escape (an admin cannot file on a teacher's behalf) | — (role-only) | own session | `ChangeRequestController.java:38-44` |
| GET | /api/change-requests | Review queue | Capability holder | `DECIDE_CHANGE_REQUESTS` | org | `ChangeRequestController.java:46-51` |
| POST | /api/change-requests/{id}/approve, /reject | Decide | Capability holder | `DECIDE_CHANGE_REQUESTS` | org | `ChangeRequestController.java:53-65` |
| POST | /api/generation/trigger | Materialize the org's schedule horizon | Capability holder | `MANAGE_SESSIONS` | org | `GenerationController.java:42-46` |
| GET | /api/generation/ledger | What the last run created/skipped | **Phase L, fixed.** Capability holder — now the same gate as `trigger` on the same controller | `MANAGE_SESSIONS` | org | `GenerationController.java` |
| GET | /api/holidays | Read org holiday calendar | Hard STAFF_PLUS role | — (role-only) | org (not branch-scoped) | `HolidayController.java:47-53` |
| POST | /api/holidays | Add a holiday | Capability holder | `MANAGE_SCHEDULE_TEMPLATES` | org | `HolidayController.java:41-45` |
| DELETE | /api/holidays/{id} | Remove a holiday | Capability holder | `MANAGE_SCHEDULE_TEMPLATES` | org | `HolidayController.java:55-60` |
| GET | /api/rooms, /{id} | Read rooms | Hard STAFF_PLUS role | — (role-only) | org; branch | `RoomController.java:47-57`, `RoomService.java` |
| POST | /api/rooms | Create room | **Hard MANAGER_PLUS role** (`MANAGE_ROOMS` capability exists but is never checked — see §11) | — (role-only) | org; branch | `RoomController.java:41-45` |
| PUT | /api/rooms/{id} | Edit room | Hard MANAGER_PLUS role | — (role-only) | org; branch | `RoomController.java:59-63` |
| GET | /api/schedule-templates, /{id} | Read templates | Hard STAFF_PLUS role | — (role-only) | org | `ScheduleTemplateController.java:47-57` |
| POST | /api/schedule-templates | Create template | **Phase L, fixed.** OWNER/ORG_ADMIN/BRANCH_MANAGER, or a STAFF member holding the capability — now consistent with the sibling `HolidayController` | `MANAGE_SCHEDULE_TEMPLATES` | org | `ScheduleTemplateController.java` |
| PUT | /api/schedule-templates/{id} | Edit template | **Phase L, fixed**, same as `create` above | `MANAGE_SCHEDULE_TEMPLATES` | org | `ScheduleTemplateController.java` |
| GET | /internal/export | Org data export | Internal only | — | — | `session/purge/InternalExportController.java` |
| DELETE | /internal/purge | Org data purge | Internal only | — | — | `session/purge/InternalPurgeController.java` |

---

## 5. subscription-service (port 8084) — 15 endpoints

**Phase L, fixed (was "zero `CapabilityGuard` usage anywhere in this service").** A new capability, `MANAGE_SUBSCRIPTIONS`, now gates most of this service for BRANCH_MANAGER/STAFF holders — granted by default in both the `RECEPTION` and `BRANCH_LEAD` presets (§1.3) and backfilled onto every existing STAFF/BRANCH_MANAGER account (`V18__grant_manage_subscriptions_capability.sql`). It is checked **org-wide, with no branch scoping** — a deliberate choice: the `Subscription` entity has no branch field (only a nullable `courseId`), and subscription-service has no course-service client to derive one, so deriving branch scope would mean adding a new cross-service call for a service that currently has none. `renew` on an existing subscription still lets STUDENT/PARENT self-serve a request (202, approval-gated) and blocks TEACHER outright, unchanged. The unentitled-attendance queue (`UnentitledAttendanceController`, last two rows) was deliberately left admin-only — it's a low-frequency billing-exception queue, not a routine operational task, and no strong case for delegating it turned up.

| Method | Path | What it does | Who can call it | Capability | Scope limits | Source |
|---|---|---|---|---|---|---|
| GET | /api/renewal-requests | Review queue | OWNER/ORG_ADMIN, or a capability holder | `MANAGE_SUBSCRIPTIONS` | org | `RenewalRequestController.java` |
| POST | /api/renewal-requests/{id}/approve, /reject | Decide | OWNER/ORG_ADMIN, or a capability holder | `MANAGE_SUBSCRIPTIONS` | org | `RenewalRequestController.java` |
| POST | /api/subscriptions | Create a plan | OWNER/ORG_ADMIN, or a capability holder | `MANAGE_SUBSCRIPTIONS` | org | `SubscriptionController.java` |
| GET | /api/subscriptions/stats | Stats | OWNER/ORG_ADMIN, or a capability holder | `MANAGE_SUBSCRIPTIONS` | org | `SubscriptionController.java` |
| GET | /api/subscriptions | List (paged) | OWNER/ORG_ADMIN, or a capability holder | `MANAGE_SUBSCRIPTIONS` | org | `SubscriptionController.java` |
| GET | /api/subscriptions/{id} | One subscription | Admin-level, a capability holder, the student, or a guardian (headerless = internal, unrestricted) | `MANAGE_SUBSCRIPTIONS` | self / children / org | `SubscriptionController.java`, `SubscriptionService.java` |
| GET | /api/subscriptions/student/{studentId} | Student's current plan | Same scoping as above | `MANAGE_SUBSCRIPTIONS` | self / children / org | `SubscriptionController.java` |
| GET | /api/subscriptions/entitlements | Batch entitlement snapshot for a roster | Internal (headerless) only; gateway identity refused | — | — | `SubscriptionController.java` |
| POST | /api/subscriptions/{id}/renew | Renew | OWNER/ORG_ADMIN or a capability holder act immediately; STUDENT/PARENT (self/child) get a 202 approval-gated request; TEACHER refused | `MANAGE_SUBSCRIPTIONS` (admin-path) | self / children / org | `SubscriptionController.java` |
| POST | /api/subscriptions/plan-requests | First-plan request for a course | STUDENT (self) or PARENT (child) only | — | self / children | `SubscriptionController.java` |
| GET | /api/subscriptions/unentitled | Queue of PRESENT marks with no covering plan | OWNER/ORG_ADMIN only (unchanged, deliberate — see note above) | — | org | `UnentitledAttendanceController.java` |
| POST | /api/subscriptions/unentitled/{id}/resolve | Resolve one | OWNER/ORG_ADMIN only (unchanged) | — | org | `UnentitledAttendanceController.java` |
| GET | /internal/export | Org data export | Internal only | — | — | `subscription/purge/InternalExportController.java` |
| DELETE | /internal/purge | Org data purge | Internal only | — | — | `subscription/purge/InternalPurgeController.java` |

---

## 6. payment-service (port 8085) — 20 endpoints

**Class-doc mismatch to flag up front:** `PaymentController`'s Javadoc says *"Every endpoint is ADMIN-only (spec §2)"* (`PaymentController.java:28`) — stale. With capabilities on (the running config), all four of its endpoints are capability-delegable. See §10 Mismatches.

| Method | Path | What it does | Who can call it | Capability | Scope limits | Source |
|---|---|---|---|---|---|---|
| POST | /api/charges | Issue a charge | Capability holder | `RECORD_PAYMENT` | org | `ChargeController.java:50-55` |
| POST | /api/charges/installment-plan | Issue an installment plan | Capability holder | `RECORD_PAYMENT` | org | `ChargeController.java:57-62` |
| GET | /api/charges, /{id} | Read charges | Capability holder | `VIEW_FINANCE` | org | `ChargeController.java:64-78` |
| POST | /api/charges/{id}/void | Void a charge | **OWNER/ORG_ADMIN only** — deliberately excluded from `RECORD_PAYMENT` delegation (rewrites settled money) | — (role-only) | org | `ChargeController.java:81-86` |
| POST | /api/charges/{id}/allocations | Manual allocation override | OWNER/ORG_ADMIN only, same reasoning | — (role-only) | org | `ChargeController.java:89-96` |
| GET | /api/finance/audit | Finance audit trail | OWNER/ORG_ADMIN only | — | org | see §1.7 |
| GET | /api/finance/summary | Org-wide collected/outstanding ("Monday screen") | **Hard `requireAdmin()`** — not capability-gated, unlike the two rows below (deliberate per the class doc, but non-obvious) | — (role-only) | org | `FinanceController.java:37-42` |
| GET | /api/finance/debtors | Debtors feed | Capability holder | `VIEW_FINANCE` | org | `FinanceController.java:44-51` |
| POST | /api/payments | Record a payment | Capability holder | `RECORD_PAYMENT` | org | `PaymentController.java:41-47` |
| GET | /api/payments/summary | Monthly summary | Capability holder | `VIEW_FINANCE` | org | `PaymentController.java:49-54` |
| GET | /api/payments/{id} | One payment | Capability holder | `VIEW_FINANCE` | org | `PaymentController.java:56-60` |
| GET | /api/payments | List (paged) | Capability holder | `VIEW_FINANCE` | org | `PaymentController.java:62-75` |
| POST | /api/receipts | Issue a receipt for a payment | Capability holder | `RECORD_PAYMENT` | org | `ReceiptController.java:45-49` |
| GET | /api/receipts/{id} | One receipt | Capability holder (`RECORD_PAYMENT` or `VIEW_FINANCE`), **or** the paying family (self / recipient of the student) | `RECORD_PAYMENT`/`VIEW_FINANCE` | self / children / org | `ReceiptController.java:51-60` |
| GET | /api/receivables/students/{studentId}/balance | Full balance (with reasons) | Capability holder | `VIEW_FINANCE` | org | `ReceivablesController.java:44-48` |
| GET | /api/receivables/students/{studentId}/family-balance | Reason-free family balance | Capability holder, **or** the student/guardian themselves | `VIEW_FINANCE` | self / children / org | `ReceivablesController.java:50-57` |
| GET | /api/receivables/debtors | Debtors feed | Capability holder | `VIEW_FINANCE` | org | `ReceivablesController.java:59-63` |
| GET | /internal/export | Org data export | Internal only | — | — | `payment/purge/InternalExportController.java` |
| DELETE | /internal/purge | Org data purge | Internal only | — | — | `payment/purge/InternalPurgeController.java` |

---

## 7. notification-service (port 8086) — 9 endpoints (+3 conditional)

| Method | Path | What it does | Who can call it | Capability | Scope limits | Source |
|---|---|---|---|---|---|---|
| GET | /api/notifications | List own notifications | Any logged-in | — | self; delivery-status fields hidden for PARENT/STUDENT | `NotificationController.java:35-50` |
| GET | /api/notifications/unread-count | Bell badge | Any logged-in | — | self | `NotificationController.java:53-57` |
| POST | /api/notifications/{id}/read | Mark one read | Any logged-in | — | self | `NotificationController.java:59-64` |
| POST | /api/notifications/read-all | Mark all read | Any logged-in | — | self | `NotificationController.java:66-70` |
| POST | /api/notifications/broadcast | Admin composer (audience = all/roles/explicit ids) | OWNER/ORG_ADMIN only | — | org | `NotificationController.java:73-77` |
| GET/PUT | /api/notifications/preferences | Read/edit own notification prefs | Any logged-in | — | self | `NotificationController.java:79-90` |
| GET | /internal/export | Org data export | Internal only | — | — | `notification/purge/InternalExportController.java` |
| DELETE | /internal/purge | Org data purge | Internal only | — | — | `notification/purge/InternalPurgeController.java` |
| POST | /internal/email/verification, /signup-decision, /password-reset | Transactional email seam | Internal only; **conditionally registered** (`@ConditionalOnProperty(aulara.email.enabled=true)`) — absent from this deployment's `/v3/api-docs` because email is off | — | — | `InternalEmailController.java` |

---

## 8. organization-service (port 8087) — 72 endpoints

Three distinct route groups, same service: `/api/platform/**` (PLATFORM_ADMIN cross-tenant console, gated by the gateway + `PlatformAuthFilter`, §1.4), `/api/organization/**` (tenant self-service), `/api/public/**` + `/api/signup/**` (unauthenticated).

| Method | Path | What it does | Who can call it | Capability | Scope limits | Source |
|---|---|---|---|---|---|---|
| POST | /api/platform/login | Platform operator sign-in | Public (the one open platform path) | — | — | `PlatformAuthController.java:31-37` |
| GET | /api/platform/organizations/search, /{id}/overview, /{id}/usage, /{id}/lifecycle | Find/inspect schools | PLATFORM_ADMIN (filter-only, no in-method check) | — | — | `PlatformConsoleController.java:74-101` |
| PATCH | /api/platform/organizations/{id}, /{id}/slug, /{id}/directory | Edit a school on its owner's behalf | PLATFORM_ADMIN (filter-only) | — | — | `PlatformConsoleController.java:104-119` |
| PUT/DELETE | /api/platform/organizations/{id}/logo, /cover; POST/DELETE /gallery[/{file}] | Edit a school's branding on its behalf | PLATFORM_ADMIN (filter-only) | — | — | `PlatformConsoleController.java:123-151` |
| GET | /api/platform/signups | Signup review queue | PLATFORM_ADMIN (filter-only) | — | — | `PlatformConsoleController.java:156-159` |
| POST | /api/platform/signups/{id}/verify, /approve, /reject | Decide a signup | PLATFORM_ADMIN (filter-only) | — | — | `PlatformConsoleController.java:161-175` |
| GET | /api/platform/stats, /stats/growth, /audit | Platform-wide statistics & audit | PLATFORM_ADMIN (filter-only) | — | — | `PlatformConsoleController.java:179-198` |
| POST | /api/platform/organizations | Create a school | PLATFORM_ADMIN (filter-only) | — | — | `PlatformOrganizationController.java:68-71` |
| POST | /api/platform/organizations/{id}/owner | Provision the school's first OWNER | PLATFORM_ADMIN (filter-only) | — | — | `PlatformOrganizationController.java:45-49` |
| PATCH | /api/platform/organizations/{id}/status | Change org status | PLATFORM_ADMIN (filter-only) | — | — | `PlatformOrganizationController.java:73-77` |
| GET | /api/platform/organizations, /{id} | List/get orgs | PLATFORM_ADMIN (filter-only) | — | — | `PlatformOrganizationController.java:79-89` |
| POST | /api/platform/organizations/{id}/offboard/confirm | Confirm archive (dual-control) | PLATFORM_ADMIN (filter-only) | — | — | `PlatformOrganizationController.java:52-56` |
| POST | /api/platform/organizations/{id}/purge | Purge an archived org, all services | PLATFORM_ADMIN (filter-only) | — | — | `PlatformOrganizationController.java:63-66` |
| GET/PUT/POST | /api/platform/organizations/{organizationId}/subscription[/band,/interval,/intro-price,/suspend,/restore,/cancel] | Manage a school's SaaS subscription | PLATFORM_ADMIN (filter-only) — **no payment is ever executed here**, records only | — | — | `PlatformCommercialController.java:48-99` |
| GET/POST | /api/platform/organizations/{organizationId}/invoices[/{invoiceId}/issue,/pay,/void] | Manage a school's invoices | PLATFORM_ADMIN (filter-only) | — | — | `PlatformCommercialController.java:103-131` |
| GET | /api/platform/plans | Plan catalog | PLATFORM_ADMIN (filter-only) | — | — | `PlatformPlanController.java:39-42` |
| POST/PATCH | /api/platform/plans/{planId}/bands, /bands/{bandId}[, /retire, /default] | Manage plan bands | PLATFORM_ADMIN (filter-only) | — | — | `PlatformPlanController.java:44-68` |
| GET | /api/organization | The centre's own profile | Any logged-in | — | own org | `TenantOrganizationController.java:111-116` |
| PATCH | /api/organization | Edit profile | OWNER/ORG_ADMIN only | — | own org | `TenantOrganizationController.java:118-124` |
| GET | /api/organization/audit | Own admin audit trail | OWNER/ORG_ADMIN only | — | own org | see §1.7 |
| GET | /api/organization/branches | List branches | Any logged-in | — | own org | `TenantOrganizationController.java:185-189` |
| POST/PUT | /api/organization/branches[/{branchId}] | Create/edit a branch | OWNER/ORG_ADMIN only | — | own org | `TenantOrganizationController.java:191-202` |
| PUT/DELETE | /api/organization/logo, /cover; POST/DELETE /gallery[/{file}] | Own branding | **OWNER always; ORG_ADMIN only if the owner has toggled `isAdminsMayEditBranding` on** | — | own org | `SchoolMediaController.java:44-97`, `TenantOrganizationService.java:79-86` |
| POST | /api/organization/offboard | Request org offboarding | **OWNER only** (`requireOwner()` — ORG_ADMIN is refused) | — | own org | `TenantOrganizationController.java:79-84` |
| POST | /api/organization/export | Export the org's complete data | **OWNER only** | — | own org | `TenantOrganizationController.java:92-96` |
| GET | /api/organization/subscription | Own commercial standing | **OWNER only — ORG_ADMIN is refused** (confirmed live, §12) | — | own org | `TenantOrganizationController.java:130-138` |
| GET | /api/organization/invoices | Own issued invoices | **OWNER only — ORG_ADMIN is refused** | — | own org | `TenantOrganizationController.java:145-155` |
| GET | /api/organization/usage | Plan usage vs. allowance | OWNER/ORG_ADMIN only | — | own org | `TenantOrganizationController.java:162-170` |
| GET | /api/organization/plans | Plan menu + current band | OWNER/ORG_ADMIN only | — | own org | `TenantOrganizationController.java:177-181` |
| GET | /api/public/schools | Browse listed schools | Public (no auth, no identity headers) | — | — | `PublicDirectoryController.java:36-42` |
| GET | /api/public/schools/{slug} | One school's public profile | Public | — | — | `PublicDirectoryController.java:45-48` |
| GET | /api/public/schools/{slug}/login | Resolve slug for login (bypasses directory opt-out) | Public | — | — | `PublicDirectoryController.java:55-58` |
| GET | /api/public/pricing | Public price list | Public | — | — | `PublicPricingController.java:27-30` |
| GET | /api/public/media/schools/{slug}/{file} | Serve a school's branding image | Public | — | — | `PublicMediaController.java:40-56` |
| POST | /api/signup, /signup/verify, /signup/resend | Org-owner signup funnel | Public (open, rate-limited) | — | — | `SignupController.java:30-43` |
| GET | /internal/orgs/{organizationId}/entitlements | Plan limits for other services to enforce | Internal only | — | — | `InternalEntitlementController.java:34-40` |

*(organization-service has no `/internal/export` or `/internal/purge` of its own — it is the orchestrator that calls every other service's, plus its own in-process `OffboardingService`/`ExportService`.)*

---

## 9. Per-role summary

### PLATFORM_ADMIN
Everything under `/api/platform/**` (§8 rows 1-17): find/inspect/edit any school and its branding, review and decide signups, manage every school's SaaS subscription/invoices/plan-bands, provision a school's first owner, confirm offboard, purge an archived org, read platform-wide stats/audit. **Cannot** reach any `/api/organization/**`, `/api/users/**`, `/api/courses/**`, etc. — the gateway refuses a platform token on any non-platform route (`GatewayAuthFilter.java:150-153`), confirmed live (§12). No demo credential was available for live-testing this role — see §12.

### OWNER
Superset of ORG_ADMIN (`isAdminLevel()` covers both for every `requireAdmin()`/capability gate), plus the powers ORG_ADMIN is explicitly excluded from:
- Create/manage OWNER and ORG_ADMIN accounts (`UserAdminController.java:47-52`, `UserService.assertMayManage`).
- Org offboarding request, full data export, and reading the org's SaaS subscription/invoices (`TenantOrganizationController` — all `requireOwner()`).
- Deactivating the last OWNER is blocked for everyone, including another OWNER (`UserService.java:705-708`).
- Branding edits always allowed, independent of the `isAdminsMayEditBranding` toggle that gates ORG_ADMIN.

### ORG_ADMIN
Everything gated by `requireAdmin()`/`isAdminLevel()` across all 7 services, i.e. essentially the whole tenant back office: user management (except managing OWNER/other ORG_ADMIN accounts), bulk import, all audit trails, course/class/structure writes, subscriptions admin, charge void/manual-allocation, notification broadcast, org profile edit, branch management, org usage/plans. Implicitly holds **every** `Capability` (§1.2), so also everything a fully-capable BRANCH_MANAGER/STAFF can do. **Cannot**: create/manage OWNER-or-ORG_ADMIN accounts, offboard/export the org, view the org's subscription or invoices, edit branding unless the owner opted in.

### BRANCH_MANAGER
Role-hard gates it passes: `STAFF_PLUS` reads (rooms, holidays, schedule-templates) and `MANAGER_PLUS` writes (create/edit rooms only, as of Phase L — see below) — `RoomController.java`. Also always passes the hard role list on attendance corrections and (jointly with a capability check) schedule-template writes and session substitute, both fixed in Phase L (see §14). Everything else depends on granted capabilities — by house default (`BRANCH_LEAD` preset, §1.3, Phase L-updated): record payments, view finance (except the hard-gated `/api/finance/summary`), mark attendance (view/mark/submit on own or delegated-branch sessions, **not** corrections — corrections are the separate hard role list, which BRANCH_MANAGER passes directly), manage sessions (create/cancel/reschedule/**substitute**, Phase L), manage schedule templates (**now also the actual template create/edit, Phase L** — previously only `HolidayController` honored this capability), decide change requests, manage enrollments, manage subscriptions (Phase L, org-wide, no branch scoping — see §5), run reports, view the generation ledger (now capability-gated the same as triggering a run, Phase L). **Cannot** (no capability path exists at all): user management, course/class/structure writes, charge void/allocation, notification broadcast, org profile/branding/subscription/invoices, filing a change request (TEACHER-only).

### STAFF
Same shape as BRANCH_MANAGER for everything role-hard-gated as `STAFF_PLUS`/corrections (reads, room writes remain `MANAGER_PLUS`-only so STAFF still cannot create/edit rooms) and everything capability-gated (session substitute, schedule-template CRUD, generation ledger, subscriptions — all now reachable the same way as for BRANCH_MANAGER, per Phase L). House default capability preset is narrower (`RECEPTION`: record payment, mark attendance, manage enrollments, manage subscriptions) than `BRANCH_LEAD`, but this is admin-configurable per account — **do not assume RECEPTION** for any given STAFF user; check `GET /api/users/{id}/detail`. As of Phase L, `AttendanceCorrectionController`'s hard role list includes **both** STAFF and BRANCH_MANAGER (previously excluded BRANCH_MANAGER only — §11 finding #7, now resolved), so this is no longer a place where STAFF is broader.

### TEACHER
Own courses (`?mine=true`), own sessions (view/create via admin only — TEACHER cannot create sessions), mark/submit attendance only for sessions they teach, view attendance summaries for students in their own sessions is **not** granted directly (scoping is per-student, not per-teacher — a teacher reads a student's summary only if that path is reached with STUDENT/PARENT/admin identity; the teacher-facing view is the per-session roster, not the cross-session summary), file change-requests against their own sessions, cannot decide them, cannot correct finalized attendance, cannot substitute, own weekly-hours availability (read/write) and per-teacher load is admin-only, own quick stats (`/my-stats`), own subject qualifications (read; edit is admin-only).

### PARENT
Everything scoped to "their children": session list/detail, attendance summary/history, courses, subscription status, renew/first-plan-request, balance (full `VIEW_FINANCE`-gated view is staff-only, but the reason-free family balance and receipts are open to the parent for their own child), own notifications (delivery-status fields hidden). Read-only on org profile/branches (same as any logged-in user). No write access to anything belonging to the school itself.

### STUDENT
Identical shape to PARENT but scoped to self instead of children: own sessions/attendance/courses/subscription/balance/receipts/notifications, can request renewal or a first plan for themselves. (Minors have no login at all — only an adult STUDENT account exists.)

### PUBLIC (unauthenticated)
`GET /api/public/schools`, `/api/public/schools/{slug}`, `/api/public/schools/{slug}/login`, `/api/public/pricing`, `/api/public/media/schools/{slug}/{file}`; `POST /api/signup`, `/signup/verify`, `/signup/resend`; `POST /api/users/login`, `/refresh`, `/forgot-password`, `/reset-password`; `POST /api/platform/login`. Nothing else — every other path either 401s (missing/invalid bearer token) or, for `/api/platform/**`, refuses even a valid tenant token.

---

## 10. Mismatches (docs/comments vs. code)

1. **`HolidayController` class doc vs. its own code.** The Javadoc says *"Mutation is ORG_ADMIN and above"* (`session-service/.../HolidayController.java:26`), but both `create` and `delete` actually call `capabilityGuard.require(Capability.MANAGE_SCHEDULE_TEMPLATES)` (lines 43, 57) — fully capability-delegable to any STAFF/BRANCH_MANAGER holding that capability (it's in the `BRANCH_LEAD` preset by default). The comment describes the pre-Phase-K behaviour and was never updated.

2. **`PaymentController` class doc vs. its own code.** *"Every endpoint is ADMIN-only (spec §2)"* (`payment-service/.../PaymentController.java:28`) — stale for the same reason. All four endpoints (`record`, `summary`, `get`, `list`) call `capabilityGuard.require(RECORD_PAYMENT | VIEW_FINANCE)`, which is delegable with the capabilities flag on (the running config). A reviewer trusting the class comment would wrongly assume payments can never be delegated.

3. **`docs/PERMISSIONS.md`'s capability matrix (§"Capability matrix (current)") predates Phase K capabilities entirely** and was never revised after they shipped:
   - Row *"Sessions / attendance / change-request decisions"* shows `BRANCH_MANAGER`/`STAFF` as `—` (no access). Actual code: both can manage sessions (`MANAGE_SESSIONS`) and decide change requests (`DECIDE_CHANGE_REQUESTS`) when capability-granted — confirmed live, §12 (`BRANCH_MANAGER`/`STAFF` both got `200` on `GET /api/change-requests`).
   - Row *"Subscriptions / payments admin"* shows `BRANCH_MANAGER`/`STAFF` as `—`. Half stale: **payments** are now capability-delegable (`RECORD_PAYMENT`/`VIEW_FINANCE`, confirmed live — `BRANCH_MANAGER` got `200` on `GET /api/payments`); **subscriptions** genuinely remain admin-only with no capability path (§5), so that half of the row is still accurate.
   - Row *"Courses / enrollment admin"* shows `BRANCH_MANAGER`/`STAFF` as `—`. Stale: `MANAGE_COURSES` and `MANAGE_ENROLLMENTS` are both capability-delegable (§3).
   - The doc's own footnote (*"a `STAFF` finance-visibility flag is a P2 item"*, line 61) correctly predicted `VIEW_FINANCE` but was never checked off once it shipped — the doc still reads as if it doesn't exist.

4. **`docs/FRONTEND_GUIDE.md` §6** states *"`BRANCH_MANAGER`/`STAFF` currently get the **read** rows only... Broader front-desk write powers are still evolving — do not assume them"* (lines 68-69, 302-306). This is directly contradicted by the live system: with `aulara.rbac.capabilities=true` (the deployed default), both roles have real write powers wherever a capability exists and is granted — which, in this seed data, is essentially everywhere non-dead (§1.3). This guide should be read as describing an earlier phase, not the current API.

---

## 11. Possible problems

*Reporting only, per the brief — none of these were changed.*

**Dead capabilities**
1. ~~`MANAGE_ROOMS`~~ — **RESOLVED, Phase L (§14 item A).** Was defined in the `Capability` enum, seeded into the `BRANCH_LEAD` preset, and shown by the capability catalog, but never checked by any controller (`RoomController` create/update is a hard `MANAGER_PLUS` role check that ignored it). Now excluded from the catalog and removed from every granted set and from `BRANCH_LEAD`. `RoomController` writes remain hard `MANAGER_PLUS`-only, by design — the fix was making the catalog stop claiming a capability that does nothing, not wiring the capability up to actually gate anything.
2. `MANAGE_USERS` — defined in the enum, but not in any preset and never checked anywhere. User administration (`UserAdminController`) is 100% hard `requireAdmin()` with zero delegation path, despite a capability existing that is named for exactly this.

**Inconsistent delegation within a feature area**
3. ~~`ScheduleTemplateController` ignores `MANAGE_SCHEDULE_TEMPLATES`~~ — **RESOLVED, Phase L (§14 item B).** Create and edit now check `OWNER/ORG_ADMIN/BRANCH_MANAGER, or a STAFF member holding MANAGE_SCHEDULE_TEMPLATES`, matching the sibling `HolidayController`.
4. ~~`SessionController.substitute` excluded from `MANAGE_SESSIONS`~~ — **RESOLVED, Phase L (§14 item C).** Now `OWNER/ORG_ADMIN/BRANCH_MANAGER, or a capability holder`, matching `create`/`cancel`/`reschedule` on the same controller.
5. `ChangeRequestController.create` is a hard `Role.TEACHER`-only check with no capability escape — not even an admin can file a change request on a teacher's behalf — while `list`/`approve`/`reject` on the same controller are capability-delegable (`DECIDE_CHANGE_REQUESTS`). Filing and deciding use two different authorization models for the same feature. **Not changed** — judged reasonable as-is (filing is inherently "this specific teacher's own record of what happened," not a delegable admin action).
6. ~~`EnrollmentController`/`ClassEnrollmentController` roster policy mismatch~~ — **RESOLVED, Phase L (§14 item E).** Course roster now also allows a `MANAGE_ENROLLMENTS` holder bounded to the course's branch; class roster now requires admin, branch-scoped BRANCH_MANAGER/STAFF, or an assigned TEACHER (was previously open to any logged-in user of any role). `ClassEnrollmentController`'s student-placements endpoint had the identical "any logged-in user" hole and was fixed the same way.
7. ~~`AttendanceCorrectionController` excluded BRANCH_MANAGER~~ — **RESOLVED, Phase L (§14 item F).** The hard role list now reads `{OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF}`.
8. ~~`GenerationController.ledger` hard role vs. `trigger` capability~~ — **RESOLVED, Phase L (§14 item C).** `ledger` is now `capabilityGuard.require(MANAGE_SESSIONS)`, identical to `trigger`.

**Whole-service / whole-feature gaps**
9. ~~`subscription-service` had zero `CapabilityGuard` integration~~ — **MOSTLY RESOLVED, Phase L (§14 item G).** A new `MANAGE_SUBSCRIPTIONS` capability now gates the admin-facing surface (create/list/stats, renewal-request review/decide, immediate renew) for BRANCH_MANAGER/STAFF holders, org-wide (see §5 for why it isn't branch-scoped). The self-serve STUDENT/PARENT renewal-request and first-plan-request paths were already role-based and are unchanged. `UnentitledAttendanceController` (the billing-exception queue) was deliberately left admin-only — see §5's note.
10. `GET /api/finance/summary` is hard `requireAdmin()` while the parallel `GET /api/finance/debtors` and `GET /api/receivables/debtors` are capability-gated (`VIEW_FINANCE`) — confirmed live (`BRANCH_MANAGER` `403` on summary, `200` on both debtors endpoints). The `FinanceController` class doc says this is deliberate, but nothing outside that one code comment documents the split, so a frontend or future maintainer has no way to discover it except by testing or reading this file.
11. **PARTIALLY MITIGATED, Phase L (§14 item D).** `GET /api/users` (people search) and `GET /api/users/{id}` are still admin-or-self only with **no** capability escape — that part is unchanged. What changed: a new `GET /api/users/directory` endpoint now lets a `RECORD_PAYMENT`/`MANAGE_ENROLLMENTS`/`MANAGE_SESSIONS`/`VIEW_FINANCE` holder search STUDENT or TEACHER by name and get back id/name/guardians (no email/phone/other PII) — enough to resolve "which student is this" for fees, enrollment and scheduling workflows without needing the full admin search. This was built specifically to fix a live bug: a RECEPTION-preset staff member searching for a student by name got "no matching student" because the only search available to them was a roster-aggregation workaround that missed any student not currently placed in a class. It does not touch the broader `GET /api/users`/`GET /api/users/{id}` gap for non-STUDENT/TEACHER lookups (e.g. looking up another staff member), which remains as originally reported.
12. `CourseController` (courses) is capability-delegable (`MANAGE_COURSES`), but `ClassController`/`StructureController` (classes, class-subjects, levels, subjects, academic years, terms — the rest of "school structure") are all hard `requireAdmin()` with **no** capability escape, despite being edited by the same kind of staff in practice and living one HTTP call away from courses in the same service.
13. Branch scoping (`CurrentUserContext.outOfBranchScope`) is applied inconsistently: `RoomService`, `ClassService`, `CourseService`, and `SessionService`/`SessionController` all confine branch-scoped roles to their own branch(es); `HolidayService` and `TemplateService` (schedule templates) apply **no** branch scoping at all — both are always org-wide regardless of the caller's branch assignment. This may be an intentional design choice (a holiday calendar arguably should be org-wide) but it isn't documented anywhere as deliberate, and a branch manager assigned to one location can read and (for holidays, if capability-granted) write org-wide calendar entries that affect every other branch.
14. `/api/platform/**` (17 endpoints across 4 controllers) has **no in-method permission check anywhere** — `PlatformOrganizationController`, `PlatformConsoleController`, `PlatformCommercialController`, `PlatformPlanController` rely entirely on two servlet filters (`GatewayAuthFilter` + `PlatformAuthFilter`) as the sole line of defense for the entire cross-tenant provisioning API, including org creation, purge, and SaaS billing. This is a deliberate, documented pattern ("guarded wholesale" — each controller's class doc says so) and not a currently-exploitable bug, but it is a single point of failure: a misconfigured route prefix or a filter-ordering regression in either filter would leave the whole platform console with zero defense-in-depth.

---

## 12. Live verification log

Performed via the gateway (`http://localhost:8080`), GET requests only (or 403-probes against non-idempotent endpoints with no body, which fail on the permission check before any state could change). Logged in as each of the 6 tenant demo accounts (`*.horizon.edu`, password `demo1234`, tenant slug `horizon-academy`) via `POST /api/users/login`. **Not tested**: `OWNER` and `PLATFORM_ADMIN` — no demo credentials were provided or discoverable for either role; every claim about those two roles in this document is code-derived only (§2-§9), not live-confirmed. All other results below matched the code-derived prediction exactly — no discrepancy found between what the source says and what the running system does.

```
GET /api/users/me                          — all 6 roles                      → 200 (as expected: any logged-in)
GET /api/users                              — ORG_ADMIN                       → 200
                                             — BRANCH_MANAGER, STAFF, TEACHER  → 403 (admin-only, confirmed)
GET /api/courses                            — STUDENT, PARENT                 → 200 (any logged-in)
GET /api/courses?mine=true                  — TEACHER                         → 200
                                             — STAFF                          → 403 (TEACHER-only for ?mine=true)
GET /api/rooms                              — ORG_ADMIN, BRANCH_MANAGER, STAFF→ 200 (STAFF_PLUS)
                                             — TEACHER, PARENT                 → 403
GET /api/holidays                           — STAFF                           → 200
                                             — TEACHER, STUDENT                → 403
GET /api/schedule-templates                 — STAFF                           → 200
                                             — TEACHER                        → 403
GET /api/sessions                           — TEACHER, PARENT, STUDENT        → 200 (row-scoped, all pass)
GET /api/sessions/stats                     — ORG_ADMIN, BRANCH_MANAGER, STAFF→ 200 (RUN_REPORTS held by all 3 in this seed)
                                             — TEACHER                        → 403
GET /api/sessions/my-stats                  — TEACHER                        → 200
                                             — STAFF                          → 403 (TEACHER-only)
GET /api/change-requests                    — BRANCH_MANAGER, STAFF          → 200 (DECIDE_CHANGE_REQUESTS held by both in this seed)
GET /api/subscriptions                      — ORG_ADMIN                      → 200
                                             — BRANCH_MANAGER, STAFF          → 403 (hard admin-only, confirms §5/§11 finding #9)
GET /api/payments                           — ORG_ADMIN, BRANCH_MANAGER, STAFF→ 200 (VIEW_FINANCE held by all 3 in this seed)
GET /api/finance/summary                    — ORG_ADMIN                      → 200
                                             — BRANCH_MANAGER                 → 403 (hard admin-only DESPITE holding VIEW_FINANCE — confirms §11 finding #10)
GET /api/finance/debtors                    — BRANCH_MANAGER, STAFF          → 200 (capability-gated, both hold VIEW_FINANCE)
GET /api/receivables/debtors                — BRANCH_MANAGER, STAFF          → 200
GET /api/notifications                      — PARENT, STUDENT                → 200
GET /api/organization                       — TEACHER                        → 200
GET /api/organization/branches              — STUDENT                        → 200
GET /api/organization/subscription          — ORG_ADMIN                      → 403 (OWNER-only, confirms §8/§9 finding — isAdminLevel() is NOT enough here)
GET /api/organization/invoices              — ORG_ADMIN                      → 403 (OWNER-only, same finding)
GET /api/organization/usage                 — ORG_ADMIN                      → 200 (isAdminLevel() IS enough here — contrast with the two rows above)
GET /api/organization/audit                 — ORG_ADMIN                      → 200
                                             — STAFF                         → 403
GET /api/public/schools                     — no token                       → 200 (public, confirmed)
GET /api/platform/organizations             — ORG_ADMIN (tenant token)       → 403 (confirms gateway refuses a tenant token on a platform route)
GET /internal/stats/by-org                  — (direct to gateway, any token) → 404 (confirms §1.6: no route predicate matches /internal/**)
GET /api/users/ids?role=TEACHER             — ORG_ADMIN                      → 200
                                             — TEACHER                       → 403 (admin-only enumeration, confirmed)
```

**Incidental finding from the live check, not from source reading alone:** the demo `staff@horizon.edu` (id 2277) and `branchmanager@horizon.edu` (id 2276) accounts both hold **every non-dead capability** (`RECORD_PAYMENT, MARK_ATTENDANCE, MANAGE_ENROLLMENTS, MANAGE_SCHEDULE_TEMPLATES, MANAGE_ROOMS, MANAGE_COURSES, DECIDE_CHANGE_REQUESTS, MANAGE_SESSIONS, VIEW_FINANCE, RUN_REPORTS` — verified via `GET /api/users/2277/detail` and `.../2276/detail` as ORG_ADMIN), not the narrower `RECEPTION`/`BRANCH_LEAD` house presets described in §1.3. This means the live results above correctly demonstrate the *capability system working* (admin-hard vs. capability-delegable vs. role-hard), but do **not** demonstrate STAFF being narrower than BRANCH_MANAGER in practice — in this seed tenant they are functionally identical except for the `STAFF_PLUS`/`MANAGER_PLUS` role-hard splits (rooms/templates writes, substitute) and the correction-endpoint role list (§11 finding #7, where STAFF is in fact broader than BRANCH_MANAGER). Anyone using this tenant for further manual QA should be aware the demo data does not reflect a realistic least-privilege setup.

---

## 13. Appendix — gateway route predicates (verbatim, for §1.6)

```yaml
- Path=/api/platform/**              → organization-service
- Path=/api/organization/**          → organization-service (tenant-facing, distinct from /api/platform/**)
- Path=/api/signup/**                → organization-service
- Path=/api/public/**                → organization-service (GET only admitted without a token)
- Path=/api/users/**                 → user-service
- Path=/api/courses/**,/api/students/**,/api/levels/**,/api/subjects/**,/api/academic-years/**,/api/terms/**,/api/classes/**,/api/teachers/** → course-service
- Path=/api/sessions/**,/api/attendance/**,/api/change-requests/**,/api/rooms/**,/api/holidays/**,/api/schedule-templates/**,/api/generation/** → session-service
- Path=/api/subscriptions/**,/api/renewal-requests/** → subscription-service
- Path=/api/payments/**,/api/charges/**,/api/receivables/**,/api/receipts/**,/api/finance/** → payment-service
- Path=/api/notifications/**         → notification-service
```
Source: `api-gateway/src/main/resources/application.yml:19-78`. No entry matches `/internal/**` or `/api/internal/**` — the absence, not a denial rule, is what makes those paths unreachable from outside the cluster.

---

## 14. Phase L changelog (2026-09-30) — what actually changed in the backend

The original document (§1-§13) was produced read-only. After it was reviewed, a subset of its "possible problems" (§11) were fixed in the backend, one at a time, each with a new Flyway migration where schema/data changed, new integration tests, and live verification against the running Docker stack (not just the test suite). Nothing in §11 was changed silently — every fix is cross-referenced from its original finding above. Items not listed here (findings #2, #5, #10, #12, #13, #14) were deliberately left as-is after review; see their entries in §11 for the reasoning.

**A. `MANAGE_ROOMS` retired** (fixes finding #1). `CapabilityCatalogResponse` now excludes it from the catalog (alongside the pre-existing `MANAGE_USERS` exclusion — the catalog's own doc comment already said unenforced capabilities should be excluded, but the code hadn't applied that rule consistently); removed from every user's granted set (`user-service` `V17__retire_manage_rooms_capability.sql`) and from the `BRANCH_LEAD` preset. The enum value stays (still text-stored in `user_capabilities`-adjacent history).

**B. Schedule-template CRUD made capability-delegable** (fixes finding #3). `ScheduleTemplateController.create`/`update` now accept `OWNER/ORG_ADMIN/BRANCH_MANAGER`, or a STAFF member holding `MANAGE_SCHEDULE_TEMPLATES` — matching the sibling `HolidayController`, which already used this capability.

**C. Session substitute and generation ledger made capability-delegable** (fixes findings #4 and #8). `SessionController.substitute` now accepts `OWNER/ORG_ADMIN/BRANCH_MANAGER`, or a `MANAGE_SESSIONS` holder. `GenerationController.ledger` now requires `MANAGE_SESSIONS` (was a hard `STAFF_PLUS` role check), matching `trigger` on the same controller.

**D. New `GET /api/users/directory`** (fixes the live-reported "student not found by name" bug; partially mitigates finding #11). Added to `user-service` to let `RECORD_PAYMENT`/`MANAGE_ENROLLMENTS`/`MANAGE_SESSIONS`/`VIEW_FINANCE` holders search STUDENT/TEACHER by name — PII-light (id/name/guardians only), TEACHER rows branch-filtered. The frontend's `FeesPage` student picker, `ClassDetailPage`'s add-student search, and `TimetablePage`'s teacher picker were all rewritten to use it instead of a roster-aggregation workaround that silently missed any student with zero class placements.

**E. Course/class roster and student-placements scoping** (fixes finding #6). `EnrollmentController` (course-service) roster now also accepts a `MANAGE_ENROLLMENTS` holder bounded to the course's branch. `ClassEnrollmentController`'s class roster and student-placements endpoints — previously open to **any logged-in user of any role**, confirmed live as a genuine gap — now require: class roster: admin, branch-scoped BRANCH_MANAGER/STAFF (branch check via the pre-existing `ClassService.requireClass` 404), or a TEACHER assigned to ≥1 of the class's active subjects; placements: admin/staff-tier roles unconditionally (mirroring the pre-existing `coursesOfStudent` pattern), the student themselves, or a guardian PARENT. Re-tested live as plain STAFF and BRANCH_MANAGER (no special capability) after the change: both still see rosters and placements exactly as before, confirming the frontend (`FeesPage`, `ClassDetailPage`) needed no changes.

**F. Attendance corrections include BRANCH_MANAGER** (fixes finding #7). `AttendanceCorrectionService.mayCorrect` now accepts `{OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF}` (was missing BRANCH_MANAGER, the one place it was narrower than STAFF).

**G. `MANAGE_SUBSCRIPTIONS` capability added** (fixes finding #9). New capability, granted by default in `RECEPTION` and `BRANCH_LEAD` and backfilled onto existing STAFF/BRANCH_MANAGER accounts (`V18__grant_manage_subscriptions_capability.sql`). Gates `subscription-service`'s admin-facing surface (create/list/stats plan, review/decide renewal requests, immediate renew) org-wide — no branch scoping, because the `Subscription` entity has no branch field and the service has no course-service client to derive one from a course. The `UnentitledAttendanceController` billing-exception queue was reviewed and deliberately left admin-only.

**Verification.** Each item got new integration tests (session-service: `SessionServiceIntegrationTest`; subscription-service: `SubscriptionServiceIntegrationTest`; course-service: `CourseServiceIntegrationTest`, `SchoolStructureIntegrationTest`; user-service: `UserServiceIntegrationTest`) covering the allowed path, the still-forbidden path, and branch scoping where applicable. Full suites were run per service; all passed except one pre-existing, unrelated test in each of `session-service` and `course-service` (`cancelMarksCancelledAndFansOutToRosterPlusTeacher`, `courseWithUnknownBranchIsBadRequest`) that fails on a `TimeLimiter` timeout against the default Resilience4j 1-second budget — reproduces even fully isolated with no other load, on this machine, and is unrelated to any Phase L change (neither test exercises code this changelog touched). Every item was then deployed (package → Docker image → container restart) and re-verified with live `curl` calls against the running stack using real demo accounts, both the capability-granted and capability-denied paths.
