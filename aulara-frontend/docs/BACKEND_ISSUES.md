# Backend v7: every issue and note found during the frontend work

Found while wiring the frontend to the 190 routes of backend version 7 (2026-10-06 … 2026-10-10). **The backend was never changed**: its 986 files still match the SHA-256 list taken at the start (re-checked at Step 17). Each item says what happens, how to see it, which code is probably responsible, and how serious it is. The `D` numbers are the rows of `docs/DEFERRED.md`.

How to reproduce: the gateway is `http://localhost:8080`; sign in with `POST /api/users/login` (`{ email, password, organizationSlug }`) to get a token and send it as `Authorization: Bearer …`. The platform operator uses `POST /api/platform/login`. Paths below are gateway paths. "Owner" = the center's OWNER account.

Severity: **Security** (exposes something that should not leave the server) · **Data** (the server stores or answers something wrong) · **UX** (a person is misled or blocked) · **Ops** (behavior around running the system).

| # | Item | Severity | Where |
|---|---|---|---|
| 1 | **D21** The data export contains password hashes and token hashes | **Security** | user-service |
| 2 | D38a A slug freed by a rename can be taken by another school at once | Security / Data | organization-service |
| 3 | D25 A substitute teacher can be any user id, even one that does not exist | Data | session-service |
| 4 | D29 / D39a A plan or a plan request can name a course that does not exist | Data | subscription-service |
| 5 | D28 A corrected attendance mark is missing from the `updatedAfter` delta | Data | session-service |
| 6 | D38c The invoice routes ignore the school in the URL | Data | organization-service |
| 7 | D34 The course service writes no audit rows | Data (traceability) | course-service |
| 8 | D35 Audit `size` is not limited; a broadcast to unknown people answers 200 | Data / UX | aulara-common, notification-service |
| 9 | D32 A balance for a student that does not exist answers 200 | Data | payment-service |
| 10 | D39c STAFF may correct a finalized mark by role, with or without MARK_ATTENDANCE | Data (rule) | session-service |
| 11 | D38b Retired bands, past intro dates and empty edits are accepted | Data | organization-service |
| 12 | D30 A student's plan route returns only the newest plan across courses | UX | subscription-service |
| 13 | D31 No family route yields a receipt id | UX | payment-service |
| 14 | D24 / D26 / D17 The teacher list is not readable by the people who need it | UX | user-service |
| 15 | D36 The sign-up rate-limit answer is misleading and the bucket counts every request | UX | api-gateway |
| 16 | D38d–f Smaller platform-console notes | UX | organization-service |
| 17 | D39b A parent's family balance answered 403 once, then 200 | UX | payment-service |
| 18 | D33 RECORD_PAYMENT without VIEW_FINANCE reads nothing | UX (by design) | payment-service |
| 19 | Plan limits are cached for 5 minutes | UX | user-service |
| 20 | The gateway answers 500 for a minute or two after a service restarts | Ops | api-gateway, discovery |
| 21 | **UserService allows capabilities for TEACHER** (the business rule says teachers act only on their own sessions) | Data (rule) | user-service |

---

## 1. D21 — The data export contains password hashes and token hashes  (Security — first to fix)

- **What happens.** `POST /api/organization/export` (OWNER only) answers one bundle with every service's rows. The `user-service` part includes `users[].password` (bcrypt hashes), `refresh_tokens[].token_hash` and `password_reset_tokens[].token_hash`. Checked live on 2026-10-10: 28 of 31 user rows carry a `$2a$10$…` hash (minors have none), 317 refresh-token rows carry a `token_hash`, 5 reset tokens are present.
- **Reproduce.** Sign in as the owner, `POST /api/organization/export`, read `data["user-service"].users[0].password` and `data["user-service"].refresh_tokens[0].token_hash`.
- **Probably responsible.** `user-service/.../purge/OrgExportService.java` exports whole tables by name (`users`, `refresh_tokens`, `password_reset_tokens`, …) with no column filter; `organization-service/.../ExportService.java` and `OrgExportService.java` assemble the bundle.
- **Why it matters.** An exported file that is emailed, stored in a drive or left in Downloads hands over offline-crackable password hashes of every person at the center (staff, teachers, parents), and token hashes. The frontend deliberately saves the bundle exactly as the server sends it (hiding fields in the browser would misrepresent the export), so the fix belongs in the export service: drop `password`, `token_hash` and the token tables from the export (or export them only as counts).

## 2. D38a — A slug freed by a rename can be taken by another school at once  (Security / Data)

- **What happens.** `PATCH /api/platform/organizations/{id}/slug` keeps the old slug only in `slugHistory`; the old slug is not reserved. Renaming school A from `x` to `y` and then renaming school B to `x` answers 200. People who still type the old address (or follow an old public link) reach a different school's login page.
- **Reproduce.** Platform token: create two schools `a` and `b`; rename `a` to `a2`; `PATCH …/{b}/slug {"slug":"a"}` → 200.
- **Probably responsible.** `organization-service/.../PlatformSchoolService.changeSlug` (checks only the live `organizations.slug`, not `organization_slug_history`).
- **Severity.** Medium: needs the platform operator, but a reused address is a phishing/mix-up risk.

## 3. D25 — A substitute teacher can be any user id  (Data)

- **What happens.** `POST /api/sessions/{id}/substitute` answers 200 for a parent's id or an id that does not exist. Also `GET /api/sessions?scope=` ignores an unknown scope (200, no filter).
- **Reproduce.** Owner: `POST /api/sessions/{plannedSessionId}/substitute {"substituteTeacherId": 999999}` → 200.
- **Probably responsible.** `session-service/.../SessionController.substitute` → `SessionService.substitute` (no check with user-service that the id is an active TEACHER).
- **Severity.** Medium for data (a session nobody can teach, notifications to a non-teacher); the screens only offer active teachers.

## 4. D29 / D39a — A plan or a plan request can name a course that does not exist  (Data)

- **What happens.** `POST /api/subscriptions` answers 201 and `POST /api/subscriptions/plan-requests` answers 202 for `courseId` 999999. The request then waits in the admin queue as "Course #999999". Found again in Step 16 (two probe requests had to be rejected).
- **Reproduce.** As a parent or adult student: `POST /api/subscriptions/plan-requests {"studentId":<own child>,"courseId":999999}` → 202; as the owner `GET /api/renewal-requests?status=PENDING`.
- **Probably responsible.** `subscription-service/.../SubscriptionService` (create and request paths never ask course-service whether the course exists).
- **Severity.** Medium (junk rows, an admin can approve a plan for nothing); the screens only offer real courses.

## 5. D28 — A corrected attendance mark is missing from the `updatedAfter` delta  (Data)

- **What happens.** `GET /api/attendance/students/{id}?updatedAfter=` does not return a mark that was corrected after that time: the correction appends a row but never moves the attendance record's `updatedAt`, although the code comment says it does. The full list shows the corrected status; the delta does not.
- **Reproduce.** Finalize a session with a student PRESENT; note the time; correct the mark to ABSENT with `POST /api/sessions/{id}/attendance/corrections`; `GET /api/attendance/students/{id}?updatedAfter=<time before the correction>` omits it; the same call without `updatedAfter` shows ABSENT.
- **Probably responsible.** `session-service/.../AttendanceCorrectionService.correct`.
- **Severity.** Medium for data freshness; the frontend refreshes with the full read when the tab returns.

## 6. D38c — The invoice routes ignore the school in the URL  (Data)

- **What happens.** `POST /api/platform/organizations/{orgId}/invoices/{invoiceId}/issue|pay|void` act on the invoice id whatever `orgId` the URL names (a call under school B on school A's invoice answered with that invoice's own state error, 409). `GET …/{unknown}/invoices` answers 200 `[]`.
- **Reproduce.** Platform token: `POST /api/platform/organizations/<B>/invoices/<an invoice of A>/issue` → the answer is about A's invoice.
- **Probably responsible.** `organization-service/.../PlatformCommercialController` (the path variable `organizationId` is not passed to `InvoiceService.issue/markPaid/voidInvoice`).
- **Severity.** Medium: an operator's typo in a script can change another school's invoice.

## 7. D34 — The course service writes no audit rows  (Data / traceability)

- **What happens.** `GET /api/academic/audit` is always empty: a course, a group or an enrolment change leaves no trace. The People, Scheduling, Finance and Organization trails fill.
- **Reproduce.** Owner: `PATCH /api/courses/{id} {"name":"…"}`, then `GET /api/academic/audit` → `items: []`.
- **Probably responsible.** `course-service` has the audit reader (`CourseAuditController`, `AuditConfig`) but no code that records changes.
- **Severity.** Medium for accountability.

## 8. D35 — Audit `size` is not limited; a broadcast to unknown people answers 200  (Data / UX)

- **What happens.** (a) the five audit routes honor `size=1000` (no clamp); (b) `POST /api/notifications/broadcast` with `userIds` that do not exist answers 200 with no validation; (c) `GET /api/notifications` answers `sendStatuses: []` for staff on a broadcast row and `null` for a parent or student (as designed).
- **Reproduce.** `GET /api/users/audit?size=1000` → 1000 rows; `POST /api/notifications/broadcast {"userIds":[999999],"title":"x","message":"y"}` → 200.
- **Probably responsible.** `aulara-common/.../AbstractAuditController.list`; `notification-service/.../NotificationController.broadcast` and `AudienceResolver`.
- **Severity.** Low.

## 9. D32 — A balance for a student that does not exist answers 200  (Data)

- **What happens.** `GET /api/receivables/students/999999/balance` answers 200 with an empty balance instead of 404.
- **Reproduce.** As the owner, that call.
- **Probably responsible.** `payment-service/.../ReceivablesController.balance` (no existence check).
- **Severity.** Low (the Fees page then shows an empty balance for a mistyped id).

## 10. D39c — STAFF may correct a finalized mark by role, with or without MARK_ATTENDANCE  (Data / rule)

- **What happens.** `POST /api/sessions/{id}/attendance/corrections` is allowed to OWNER, ORG_ADMIN and any STAFF by role. A finance or capability-less staff member passes the guard, although they cannot even read the attendance sheet (403). The frontend keeps attendance corrections behind the attendance sheet (D40, kept by decision).
- **Reproduce.** Staff with the FINANCE preset: the correction call answers 400/404 (guard passed) instead of 403.
- **Probably responsible.** `session-service/.../AttendanceController.correct` guard (role list without the capability).
- **Severity.** Low to medium (an inconsistent rule).

## 11. D38b — Retired bands, past intro dates and empty edits are accepted  (Data)

- **What happens.** `PUT …/subscription/band` accepts a RETIRED band; `POST …/subscription/intro-price` accepts an `until` in the past; `PATCH /api/platform/plans/bands/{id}` with `{}` and a second `retire` answer 200.
- **Reproduce.** Platform token: retire a band, then assign it to a school → 200.
- **Probably responsible.** `organization-service/.../SaasSubscriptionService.assignBand` / `setIntroPrice`; `PlanAdminService`.
- **Severity.** Low.

## 12. D30 — A student's plan route returns only the newest plan across courses  (UX)

- **What happens.** `GET /api/subscriptions/student/{id}` answers the newest plan across ALL courses; plans are per course, so a student with plans in two courses shows only one, and no family route lists the others (`GET /api/subscriptions` is admin-only).
- **Reproduce.** A student with an active plan in course A and a newer one in course B: the family calls return only B's.
- **Probably responsible.** `subscription-service/.../SubscriptionController` + `SubscriptionService` (latest-by-student lookup).
- **Severity.** Medium for families. The family card names the course and says "Only the most recent plan is shown" (decision, Step 10).

## 13. D31 — No family route yields a receipt id  (UX gap)

- **What happens.** `GET /api/receipts/{id}` is allowed for a guardian or the adult student, but nothing a family can read carries a receipt id (`family-balance` has no payment or receipt ids; the payments list is VIEW_FINANCE only; no notification names a receipt).
- **Reproduce.** As a parent: `GET /api/receivables/students/{child}/family-balance` — no ids; `GET /api/payments` → 403.
- **Probably responsible.** `payment-service/.../FamilyBalanceResponse` and `ReceivablesController`.
- **Severity.** Medium for families (they must ask the front desk). Kept by decision, Step 11.

## 14. D24 / D26 / D17 — The teacher list is not readable by the people who need it  (UX gap)

- **What happens.** `GET /api/users?role=TEACHER` is OWNER/ORG_ADMIN only. So: a branch manager or front desk with MANAGE_COURSES can create a course but not add a group (a group needs a `teacherId`, D24); a teacher cannot propose a substitute in a change request, so SUBSTITUTION requests are not offered (D26); choosing a substitute is for owners and administrators only (D17).
- **Reproduce.** Branch manager (BRANCH_LEAD): `GET /api/users?role=TEACHER` → 403.
- **Probably responsible.** `user-service/.../UserAdminController.search` (role filter rule).
- **Severity.** Medium for branch managers. All three are kept by decision.

## 15. D36 — The sign-up rate-limit answer is misleading  (UX)

- **What happens.** The gateway's 429 on sign-up, verify, resend, forgot-password and reset-password says "Too many login attempts; please try again later", carries no `code` and no `Retry-After`; ONE bucket of 10 requests an hour per IP counts every request, successful or not, so five people behind one school's network share it. `SignupException`'s Javadoc lists an `invalid_token` code that is never thrown (verify only answers `verification_expired`). Picture URLs carry the host the server was configured with (`http://localhost:8080` here). The directory has no level filter. 404 texts are English prose ("School not found with id: …").
- **Reproduce.** 11 calls to `/api/signup/verify` in an hour from one address → 429.
- **Probably responsible.** `api-gateway/.../GatewayAuthFilter.tooManyRequests` and `GatewayConfig.signupRateLimiter`; `organization-service/.../SignupException`, `PublicDirectoryService`.
- **Severity.** Low to medium.

## 16. D38d–f — Smaller platform-console notes  (UX)

- (d) A 400 for an unknown enum value (`GET /api/platform/organizations?status=NOPE`, interval `WEEKLY`) has no `message` in its body.
- (e) `POST /api/platform/signups/{id}/verify` with approval OFF makes the school live (a trial) — so Approve/Reject exist only when `aulara.signup.require-approval` is on (the frontend page was tested with it on).
- (f) The 24-hour platform token has no refresh and no sign-out call.
- **Probably responsible.** `organization-service/.../GlobalExceptionHandler`, `SignupService.complete`, `PlatformAuthController`.

## 17. D39b — A parent's family balance answered 403 once, then 200  (UX, intermittent)

- **What happens.** Once, early in the Step 15b session, `GET /api/receivables/students/6/family-balance` answered 403 for a parent of that child; minutes later it answered 200 for both parents and both children (and 403 for a child that is not theirs). The guard reads the guardians list the payment service keeps from user events, which can lag.
- **Reproduce.** Not reproduced on demand. Try: replace a student's guardians (`PUT /api/users/students/{id}/guardians`) and immediately read the family balance as the new guardian.
- **Probably responsible.** `payment-service/.../ReceivablesController.mayViewFamily` → `domain.recipientsOf`.
- **Severity.** Low; the dashboard card shows a dash and "Try again" and recovers.

## 18. D33 — RECORD_PAYMENT without VIEW_FINANCE reads nothing  (by design)

- A role with RECORD_PAYMENT but not VIEW_FINANCE (the RECEPTION preset) can record payments, raise charges and issue receipts but cannot read a payment, the payments list, a charge or a balance. The Fees page shows a "record only" state. Intentional capability split in `payment-service`.

## 19. Plan limits are cached for 5 minutes  (UX)

- **What happens.** The teacher allowance of a plan band is cached in user-service (`aulara.entitlement.cache-ttl-minutes`, default 5). After the platform lowers a band's teacher limit, creating or reactivating a teacher can still pass for up to five minutes. (Found in Step 4 while testing the upgrade prompts.)
- **Probably responsible.** `user-service/.../TeacherEntitlements`.
- **Severity.** Low.

## 20. The gateway answers 500 for a minute or two after a service restarts  (Ops)

- **What happens.** After recreating a service container (seen with organization-service and session-service, several times), the gateway answers 500 for that service's routes for 1–2 minutes until discovery catches up, although the container is already healthy.
- **Reproduce.** `docker compose up -d --no-build organization-service`, then call `GET /api/public/pricing` repeatedly.
- **Probably responsible.** `api-gateway` route resolution against `discovery-server` (Eureka registry/cache refresh intervals).
- **Severity.** Low for a rolling deployment with several instances; visible on a single-instance stack.

---

## 21. UserService allows capabilities for TEACHER  (Data / business rule)

- **What happens.** The business rule is that a teacher may only work on their own sessions and never holds capabilities or presets. The backend does not enforce it: `POST /api/users` accepts `capabilityPreset` or `capabilities` with `role: TEACHER`, `PATCH /api/users/{id}` and `PATCH /api/users/{id}/capabilities` accept them for a teacher, and `GET /api/users/capabilities/catalog` offers presets with a TEACHER default. A teacher who was given `RECORD_PAYMENT`, `MANAGE_ENROLLMENTS`, `MARK_ATTENDANCE` and `MANAGE_SUBSCRIPTIONS` then receives them in `/api/users/me` and in the token, and several services honor them (the access matrix of Step 3 measured it).
- **Reproduce.** Owner: create or pick a teacher, `PATCH /api/users/{id}/capabilities {"capabilities":["RECORD_PAYMENT"]}` → 200; sign in as that teacher, `GET /api/users/me` lists the capability.
- **Probably responsible.** `user-service/.../UserService` (create, update and the capabilities update do not reject capabilities or a preset when the role is TEACHER) and the preset catalog.
- **Suggested fix.** Refuse capabilities and presets when the role is TEACHER, in all three places: create (`POST /api/users`), update (`PATCH /api/users/{id}`) and `PATCH /api/users/{id}/capabilities` (answer 400 with a message), and drop teacher presets from the catalog.
- **Frontend meanwhile.** The forms never send them for a teacher and the app ignores any capability the server lists for a teacher (D41 in `docs/DEFERRED.md`). The three test teachers that held capabilities were reset with the product's own route.
- **Severity.** Medium: the rule is only as strong as every client that calls the API.
