# Aulara — Backend Build Plan (v2.0 — Complete System)

**Product:** Aulara — management platform for tutoring / academic-support / language-learning centers
**Scope:** Server & backend only. **Complete, production-usable system — not an MVP.**
**Stack:** Java 25 · Spring Boot 4.1.0 · Spring Cloud 2025.1.2 · Maven multi-module · PostgreSQL · MongoDB · RabbitMQ · Redis · Docker
**Owner (execution):** the development team. **Reviewer:** monitor progress, correct errors, approve merges.
**Plan version:** 2.0 (supersedes v1.0)

---

## 0. What changed in v2.0 and why

v1.0 implemented the original architecture blueprint (an MVP). Two richer specification documents are now authoritative:

1. **`Aulara - Backend System Specification.md`** — the backend spec derived from the approved UI prototype (domain model, RBAC matrix, API surface, state machines, business rules, notification triggers).
2. **`Aulara - Tutoring Center - Functional Documentation (1).md`** — the functional description of every screen/task in the approved prototype (all four roles, desktop + mobile).

**Direction from the owner:** deliver a *complete, ready-to-use system* covering every backend-relevant behavior in those documents. The v1 blueprint remains valid for infrastructure and service topology; the domain scope is now the full spec.

### 0.1 Gap analysis — what v1 missed (now in scope)

| Area | v1 (MVP) had | v2 adds (from the spec/prototype) |
|---|---|---|
| Teachers | plain USER row | `TeacherProfile` (subject area), teacher-scoped views, profile stats, notification preferences |
| Teacher workflow | — | **`SessionChangeRequest`**: teacher requests cancel/reschedule → admin review queue → approve (mutates session) / reject; teacher notified either way |
| Attendance | single-record POST | **Full flow**: roster from enrollment, bulk upsert marks, live re-marking while PLANNED, **partial submit allowed**, finalize → `Session.COMPLETED`, marked-by/marked-at audit, read-only once completed, window rule (not before start) |
| Enrollment | — (capacity noted only) | **`Enrollment`** entity (student↔course), roster endpoint, **capacity enforced with 409**, withdraw |
| Guardians | one parent per student | **`ParentStudentLink` many-to-many** (a child may have 2 guardians; every minor requires ≥1), enforced at creation in one transaction |
| Users admin | register/login/get | **Admin-created users** (no public self-registration), search + role filter + pagination, `PATCH` edit, soft-delete → `INACTIVE` (blocked from login), `/me`, nullable email/password for minors (no synthetic emails), `dateOfBirth` |
| Sessions | scheduledAt + statuses | `startTime`/`endTime`, **reschedule creates a NEW session row** + `supersededBySessionId` chain, auto-assigned teacher from course, today/upcoming/past scoped queries per role |
| Subscriptions | ACTIVE/EXPIRED | **`EXPIRING_SOON` derived status** (recomputed nightly + on touch), `price`, **renewal requests** (parent/student ask → admin confirms), renewal creates a new row (history preserved) |
| Payments | CRUD ledger | `recordedByUserId` audit, date/student filters + pagination, **monthly summary** (total collected + count) |
| Notifications | 5 event consumers, write-only log | **Read API**: list (scoped to self), unread filter, unread-count (bell badge), mark-read, mark-all-read; `title`/`relatedEntity(type,id)`/`isRead`; **full 9-trigger table**; **admin broadcast composer**; per-user notification preferences |
| Dashboards | — | Admin KPIs (active students, sessions today, active subscriptions, expiring-in-3-days), **Attention Needed** queue, parent/student home summaries (sessions left, next session, attendance rate), teacher quick stats |
| AuthZ | role header checks | **Row-level authorization everywhere**: parent sees own children only, student self only, teacher own sessions/courses only — always intersected server-side, never trusted from client input |
| Ops | — | Pagination on all lists, audit fields (`createdAt`/`updatedAt`/`createdBy` where relevant), OpenAPI on every service |

### 0.2 Decisions on the spec's open questions (owner may override)

| # | Open question | Decision (rationale) |
|---|---|---|
| 1 | Parent/Student "Renew" — instant write or approval-gated? | **Approval-gated `RenewalRequest`** (prototype copy says "the center will confirm shortly"). Admin approves → new `Subscription` row created. |
| 2 | Which attendance outcomes consume a Pack session? | **PRESENT only** (per the originally approved blueprint). `ABSENT`/`LATE` recorded but don't consume. Configurable later if the center's policy differs. |
| 3 | Is MONTHLY session-capped like PACK? | **Both expire on `endDate` passed OR `usedSessions ≥ totalSessions`, whichever comes first.** Same engine; the UI shows session usage for both. |
| 4 | Admin compose/broadcast notifications? | **Yes** — the owner's original brief explicitly lists "sending notifications" as an administration task. Not in the prototype UI, but in scope for the backend. |
| 5 | Self-service registration? | **No public registration.** All users are admin-created (prototype implies this; also closes the ADMIN self-registration hole flagged in PR #5). Gateway open path becomes login only; a bootstrap admin is seeded at first run. |
| 6 | API prefix `/api/v1`? | Keep **`/api`** (already shipped in gateway routes and services). Versioning can be introduced at the gateway if ever needed. |
| — | Payments | Still **manual office ledger only — no online/card gateway anywhere** (unchanged owner constraint). "CARD" is a label for a card payment taken at the desk. |

### 0.3 Topology decision

The 9-service topology (3 infra + 6 domain) **stands** — completeness means richer domains inside services, not more services:
- `SessionChangeRequest` + attendance live in **session-service** (they are session workflow).
- `Enrollment` lives in **course-service** (it is course membership; roster = course data).
- `RenewalRequest` lives in **subscription-service**.
- Guardian links + profiles live in **user-service**.
- Dashboard KPIs are **per-service stats endpoints** composed by the caller (UI/BFF later) — no new aggregation service.

---

## 1. Architecture recap (unchanged foundations)

| Service | Type | Port | Datastore | Responsibility (v2 scope) |
|---|---|---|---|---|
| `config-server` | Infra | 8888 | — | Centralized config (native dev / git prod) ✅ |
| `discovery-server` | Infra | 8761 | — | Eureka registry ✅ |
| `api-gateway` | Infra | 8080 | — | Single public entry, JWT validation, `X-User-*` injection ✅ (open paths change in Step 8) |
| `user-service` | Domain | 8081 | PostgreSQL | Identity, auth, profiles, guardian links, user admin, `/me` |
| `course-service` | Domain | 8082 | PostgreSQL | Catalogue, teacher assignment, **enrollment + capacity + roster** |
| `session-service` | Domain | 8083 | PostgreSQL | Sessions, scheduling, **change-request workflow**, **attendance flow**, event producer |
| `subscription-service` | Domain | 8084 | PostgreSQL | Plans, derived status, deduction, **renewal requests**, schedulers |
| `payment-service` | Domain | 8085 | PostgreSQL | Manual ledger, filters, monthly summaries |
| `notification-service` | Domain | 8086 | MongoDB | Event-driven persistence + **read/mark API**, broadcast, preferences, dispatch stubs |

Shared: RabbitMQ (`tutoring.events` topic exchange), Redis (JWT blacklist), `aulara-common` (events, error envelope, identity model).

### 1.1 Event catalogue v2 (aulara-common)

Producers embed explicit recipient lists (consistent with v1's `affectedParentIds` pattern) so notification-service stays a pure consumer.

| Event | Routing key | Producer → Consumer(s) | Trigger |
|---|---|---|---|
| `AttendanceMarkedEvent` | `attendance.marked` | session → subscription, notification | per record at attendance finalize (PRESENT deducts; ABSENT alerts parents) |
| `SessionCreatedEvent` | `session.created` | session → notification | new session scheduled → notify course's teacher |
| `SessionCancelledEvent` | `session.cancelled` | session → notification | admin direct cancel or approved CANCEL request → students+parents (+teacher if admin-initiated) |
| `SessionRescheduledEvent` | `session.rescheduled` | session → notification | admin direct reschedule or approved RESCHEDULE → students+parents |
| `ChangeRequestDecidedEvent` | `change.request.decided` | session → notification | APPROVED or REJECTED → requesting teacher |
| `SubscriptionExpiringSoonEvent` | `subscription.expiring.soon` | subscription → notification | status derivation → student+guardians+admins |
| `SubscriptionExpiredEvent` | `subscription.expired` | subscription → notification | status derivation → student+guardians+admins |
| `RenewalRequestedEvent` | `subscription.renewal.requested` | subscription → notification | parent/student asks to renew → admins |
| `PaymentRecordedEvent` | `payment.recorded` | payment → notification | admin records payment → admins (audit) + paying guardians |

### 1.2 Role → capability matrix (enforced server-side, from the spec §2)

Admin: full CRUD everywhere, direct session mutation, change-request review, payments, broadcast.
Teacher: own sessions/courses read; attendance on own sessions; change requests on own sessions; own profile/preferences.
Parent: read-only over own children (sessions, attendance, subscription); renewal request for own child; own notifications.
Student (adult): same as parent but self-scoped. Minor: no login (nullable email/password).
**Row-level rule:** every parent/student-scoped query derives the permitted `studentId` set from the caller's own links — client-supplied IDs are always intersected server-side.

---

## 2. Delivery state & step map

**Milestones:** `v0.1.0-infra` ✅ · `v0.2.0-core` (after Step 12) · `v0.3.0-domain` (after Step 15) · `v0.4.0-rc` (after Step 19) · `v1.0.0` (after Step 20).

| Step | Content | State |
|---|---|---|
| 1 | Repo, multi-module skeleton, CI, wrapper | ✅ merged |
| 2 | `aulara-common` (events v1, error envelope, identity model) | ✅ merged (#1) |
| 3 | Config Server + config-repo | ✅ merged (#2) |
| 4 | Discovery Server (Eureka) | ✅ merged (#3) |
| 5 | API Gateway (JWT, routing, header injection) — `v0.1.0-infra` | ✅ merged (#4) |
| 6 | user-service core (auth, users, students, JWT, logout blacklist) | ✅ merged (#5) |
| 7 | course-service core + resilient LB client pattern | ✅ merged (#6) |
| 8 | **user-service completion** (profiles, guardians M:N, admin-managed users, /me, search, soft-delete, bootstrap admin, login-only gateway) | ⬜ next |
| 9 | **course-service completion** (Enrollment, capacity 409, roster, PATCH, teacher scoping) | ⬜ |
| 10 | **subscription-service** (plans, EXPIRING_SOON engine, schedulers, renewal requests, events) | ⬜ |
| 11 | **session-service I** — sessions, scheduling, admin cancel/reschedule (supersede chain), scoped queries, events | ⬜ |
| 12 | **session-service II** — attendance flow + change-request workflow → tag `v0.2.0-core` | ⬜ |
| 13 | **payment-service** (ledger, filters, summaries, events) | ⬜ |
| 14 | **notification-service** (all consumers, read/mark API, broadcast, preferences) | ⬜ |
| 15 | **event backbone hardening** (DLQ, retry, idempotency, async e2e) → tag `v0.3.0-domain` | ⬜ |
| 16 | **dashboards & stats** (admin KPIs + attention queue, teacher stats, parent/student summaries) | ⬜ |
| 17 | **security & data completion sweep** (row-level authz audit, pagination, audit fields, INACTIVE enforcement) | ⬜ |
| 18 | **cross-cutting hardening** (OpenAPI everywhere, uniform errors, resilience audit, logging) | ⬜ |
| 19 | **Docker Compose + seed data** → tag `v0.4.0-rc` | ⬜ |
| 20 | **full test pass, CI images, demo script, acceptance** → tag `v1.0.0` | ⬜ |

Working agreement, branching, Conventional Commits, PR-per-step, notification checkpoints: unchanged from v1 (§0.2/§4 of v1 remain in force).

---

## 3. The remaining steps in detail

### Step 8 — user-service completion (identity done right)
**Goal:** the full identity domain from the spec §1.1/§2/§5.3 — admin-managed users, guardian M:N, profiles, no public registration.
**Tasks**
1. **Flyway V2 migration**: `users.email`/`password` nullable (minors have no login; drop synthetic emails), `users.status` (`ACTIVE`/`INACTIVE`), `created_at`/`updated_at`; new `student_profiles` (`date_of_birth`, `student_type`), `teacher_profiles` (`subject_area`); new `parent_student_links` (M:N, unique pair) migrated from `students.parent_user_id`; drop the old column.
2. **Admin-managed users**: `POST /api/users` (ADMIN) with conditional payloads — role STUDENT requires `studentType`; MINOR requires ≥1 `guardianUserIds` (each role=PARENT), links created in the same transaction; TEACHER accepts `subjectArea`. `PATCH /api/users/{id}` (ADMIN). `DELETE /api/users/{id}` → `status=INACTIVE` (soft). `GET /api/users?role=&q=&page=&size=` — search by name/email + role filter, paginated.
3. **Auth changes**: public registration **removed** (login stays the only open path; gateway open-paths updated + its tests). Bootstrap admin: on startup, if no ADMIN exists, create one from `AULARA_BOOTSTRAP_ADMIN_EMAIL`/`_PASSWORD` env (documented in config-repo). INACTIVE users cannot log in (generic 401).
4. **`GET /api/users/me`** — current user + role-specific profile (+ children summaries for parents).
5. Guardian/lookup endpoints: `GET /api/users/parents/{id}/children` (admin or that parent), `GET /api/users/students/{id}/guardians` (internal), `GET /api/users/students/{id}/parent` kept but returns **all** guardian ids (`recipientIds`) for event embedding — session/subscription services use it.
6. `GET /api/users/stats` (ADMIN): counts by role + active students (for the dashboard KPI).
**Acceptance:** minors persist with null email/password and ≥1 guardian atomically; a child can have 2 guardians; search+pagination works; INACTIVE user gets 401 on login; bootstrap admin appears on empty DB; `/me` returns role-specific payload; public register is gone (gateway 401s it); all existing tests migrated + green.

### Step 9 — course-service completion (enrollment & roster)
**Goal:** course membership with capacity — the roster that attendance and notifications depend on.
**Tasks**
1. Flyway V2: `enrollments` (course_id, student_id, status `ACTIVE`/`WITHDRAWN`, enrolled_at, unique active pair) + `courses.created_at`.
2. Endpoints: `POST /api/courses/{id}/enrollments` (ADMIN; validates student via user-service; **409 when `activeCount ≥ capacity`**; 409 on duplicate active enrollment), `DELETE /api/courses/{id}/enrollments/{studentId}` (ADMIN → WITHDRAWN), `GET /api/courses/{id}/roster` (ADMIN, or the course's own TEACHER) — enrolled students with names (batch-resolved via user-service), `GET /api/courses/{id}/enrollments/count` (internal), `GET /api/students/{studentId}/courses` (internal + parent/student scoped).
3. `PATCH /api/courses/{id}` (ADMIN, partial update; teacher revalidated when changed). Teacher scoping on reads (`GET /api/courses?mine=true` for teachers). `GET /api/courses/{id}` responses include `enrolledCount`.
4. Internal endpoint for session-service: `GET /api/courses/{id}/roster-ids` → student ids + their recipient (guardian) ids resolved… **no** — recipients resolved by session-service via user-service; roster returns student ids only (single responsibility).
**Acceptance:** enrollment beyond capacity → 409; roster visible to admin + owning teacher only; withdraw frees a seat; teacher sees only own courses with `mine=true`; counts correct.

### Step 10 — subscription-service (full commercial lifecycle)
**Goal:** plans with derived status, both schedulers, renewal-request workflow, and deduction consumer contract.
**Tasks**
1. Flyway V1: `subscriptions` (student_id, type PACK/MONTHLY, total_sessions, used_sessions, start_date, end_date, **price**, status `ACTIVE`/`EXPIRING_SOON`/`EXPIRED`, created_at) + `renewal_requests` (subscription_id, requested_by_user_id, status PENDING/APPROVED/REJECTED, reviewed_by, reviewed_at, created_at).
2. **Status engine** (single service class, the only writer of `status`): `EXPIRED` when `endDate < today` OR `usedSessions ≥ totalSessions`; else `EXPIRING_SOON` when `endDate ≤ today+3d` OR `sessionsLeft ≤ 2`; else `ACTIVE`. Recomputed (a) nightly `@Scheduled` 02:00 over non-expired rows, (b) inline on every read/write touching a subscription, (c) on deduction. Transitions into `EXPIRING_SOON`/`EXPIRED` publish their events exactly once (state-change detection, not repeat-fire).
3. Endpoints: `POST /api/subscriptions` (ADMIN; student validated via user-service; **409 if an ACTIVE or EXPIRING_SOON plan exists**), `GET /api/subscriptions/{id}` (scoped), `GET /api/subscriptions/student/{studentId}` (admin/own-parent/self; current plan incl. derived status — the endpoint session-service checks), `GET /api/subscriptions?status=&page=` (ADMIN list for the dashboard), `GET /api/subscriptions/stats` (active count + expiring-soon list for KPIs/attention queue).
4. **Renewal workflow**: `POST /api/subscriptions/{id}/renew` — ADMIN: immediately creates the new row (history preserved); PARENT (own child)/STUDENT (self): creates `RenewalRequest` PENDING + publishes `RenewalRequestedEvent` (admins notified). `GET /api/renewal-requests?status=` (ADMIN), `POST /api/renewal-requests/{id}/approve` (ADMIN → creates the new Subscription row, notifies requester), `/reject` (notifies requester). Guardian scope checks via user-service links.
5. **Deduction consumer** (`attendance.marked`): PRESENT → `usedSessions+1` (transactional, idempotent by `sessionId+studentId` — dedupe table), triggers status recompute; expiry events on flips. (Consumer wired now; hardened + e2e-verified in Step 15.)
6. Daily 08:00 expiring-soon reminder scheduler (kept from blueprint) folds into the status engine's transition events.
**Acceptance:** exclusivity 409 covers EXPIRING_SOON too; status flips exactly once per transition with events; parent renew → PENDING request + admin notification; approve → new row, old history intact; deduction idempotent under redelivery; stats endpoint feeds the KPI numbers.

### Step 11 — session-service I (scheduling)
**Goal:** session lifecycle owned correctly, including the supersede chain and role-scoped queries.
**Tasks**
1. Flyway V1: `sessions` (course_id, teacher_id — denormalized at creation from the course, start_time, end_time, status `PLANNED`/`COMPLETED`/`CANCELLED`/`RESCHEDULED`, superseded_by_session_id nullable, created_at/updated_at).
2. `POST /api/sessions` (ADMIN): course validated via course-service, **teacher auto-assigned from the course**; publishes `SessionCreatedEvent` (→ teacher). `GET /api/sessions?scope=today|upcoming|past&status=&courseId=&page=` — role-scoped: ADMIN all; TEACHER own; PARENT own children's (via enrollments of children — resolved through course+user services); STUDENT self. `GET /api/sessions/{id}` (scoped) incl. course/teacher display data.
3. `POST /api/sessions/{id}/cancel` (ADMIN; PLANNED only) → status CANCELLED + `SessionCancelledEvent` embedding recipients: enrolled students' ids + all their guardian ids (roster from course-service, guardians batch-resolved from user-service) + teacher.
4. `POST /api/sessions/{id}/reschedule` (ADMIN; body `newStartTime[/newEndTime]`; PLANNED only) → old row status RESCHEDULED, **new PLANNED row created**, `supersededBySessionId` set; `SessionRescheduledEvent` with old/new times + recipients.
5. Clients: `CourseClient` (+roster), `SubscriptionClient` (active-plan check — used in Step 12), `UserClient` (guardian batch resolution) — all via the Step-7 gateway pattern (LB RestClient + circuit breaker + 503 translation).
**Acceptance:** reschedule produces a traceable chain (old→new); cancel/reschedule blocked on non-PLANNED (409); scoped queries return exactly the caller's slice (verified per role); events carry complete recipient lists; teacher auto-assignment correct.

### Step 12 — session-service II (attendance + change requests) · 🏁 `v0.2.0-core`
**Goal:** the two teacher-critical workflows, exactly as the prototype behaves.
**Tasks**
1. Flyway V2: `attendance_records` (session_id, student_id, status nullable `PRESENT`/`ABSENT`/`LATE`, marked_by_user_id, marked_at, unique session+student) + `session_change_requests` (session_id, requested_by_user_id, type `CANCEL`/`RESCHEDULE`, proposed_start_time nullable, note, status `PENDING`/`APPROVED`/`REJECTED`, reviewed_by, reviewed_at, created_at).
2. **Attendance**: `GET /api/sessions/{id}/attendance` (owning TEACHER or ADMIN) → roster (course-service) merged with current marks + progress counts. `PUT /api/sessions/{id}/attendance` (owning TEACHER; session PLANNED; not before `startTime`) — bulk upsert `[{studentId,status}]`, re-marking allowed, each mark audited (markedBy/markedAt); students validated against the roster. **Subscription gate:** marking rejects students with no ACTIVE/EXPIRING_SOON plan (403, per blueprint) — checked via subscription-service. `POST /api/sessions/{id}/attendance/submit` (owning TEACHER) — **partial allowed**; finalizes: session → `COMPLETED`; per marked record publish `AttendanceMarkedEvent` (recipients = that student's guardians); records read-only afterwards (409 on further PUTs).
3. **Change requests**: `POST /api/sessions/{id}/change-requests` (owning TEACHER; session PLANNED; `proposedStartTime` required for RESCHEDULE) → PENDING. `GET /api/change-requests?status=&page=` (ADMIN queue). `POST /api/change-requests/{id}/approve` (ADMIN) → applies the mutation through the same domain logic as Step 11's cancel/reschedule (all its events fire) + `ChangeRequestDecidedEvent(APPROVED)` → teacher. `/reject` → `ChangeRequestDecidedEvent(REJECTED)` → teacher, session untouched. Pending requests for a session are auto-invalidated (REJECTED with system note) if the session is completed/cancelled first.
4. Attendance summary for dashboards: `GET /api/attendance/students/{studentId}/summary` (scoped) → rate % + attended/total; `GET /api/sessions/stats` (ADMIN) → sessions-today count + pending-change-request count (attention queue).
**Acceptance:** teacher of another course gets 403 on roster/marking/requests; marking before startTime or on non-PLANNED → 409/400; partial submit completes the session and locks records; PRESENT-only deduction observed downstream; approve mutates + notifies exactly like an admin action; reject leaves the session intact; the full teacher journey from the prototype (pick session → mark live → partial submit → change request) passes an integration test. **Tag `v0.2.0-core`.**

### Step 13 — payment-service (complete ledger)
**Tasks:** Flyway V1 `payments` (subscription_id, student_id, amount, method CASH/CARD/TRANSFER, paid_at, **recorded_by_user_id**, created_at). `POST /api/payments` (ADMIN; subscription + student validated; recordedBy from `X-User-Id`) → `PaymentRecordedEvent` (admins + payer guardians). `GET /api/payments?studentId=&from=&to=&page=` (ADMIN). `GET /api/payments/{id}` (ADMIN). `GET /api/payments/summary?month=` (ADMIN) → total collected + count (dashboard strip). **No payment gateway.**
**Acceptance:** validations 404; summary matches recorded rows; event observed; pagination + filters correct.

### Step 14 — notification-service (the platform, not just a log)
**Tasks**
1. Mongo `notifications`: recipientUserId, type, title, message, relatedEntityType/Id, isRead, createdAt (indexes on recipient+createdAt, recipient+isRead).
2. **Consumers for the full v2 catalogue** (§1.1) — one handler per event; fan-out one row per recipient; type/title/message templates per trigger (absence → parents; cancellation/reschedule → students+guardians(+teacher); change-request decided → teacher; expiring/expired → student+guardians+admins; renewal-requested → admins; payment → admins+guardians; session-created → teacher). Persist-before-dispatch preserved; `LoggingNotificationSender` stub (Twilio/JavaMailSender = documented extension points).
3. **Read API** (all authenticated, self-scoped): `GET /api/notifications?unread=&page=`, `GET /api/notifications/unread-count` (bell badge), `POST /api/notifications/{id}/read` (404/403 if not the caller's), `POST /api/notifications/read-all`.
4. **Admin broadcast**: `POST /api/notifications/broadcast` (ADMIN; body: audience = role(s) | explicit userIds | ALL, title, message) — resolves audience via user-service (the one deliberate REST dependency; documented), fans out rows.
5. **Preferences**: `GET/PUT /api/notifications/preferences` (per-user toggles: push/email/attendance-reminders as in the teacher profile screen); dispatch respects them (persistence always happens).
**Acceptance:** every §1.1 trigger produces correct rows for correct recipients (integration-tested with real RabbitMQ); read/mark/read-all/unread-count behave and are self-scoped; broadcast reaches the resolved audience; preferences suppress dispatch but never persistence.

### Step 15 — event backbone hardening · 🏁 `v0.3.0-domain`
**Tasks:** DLQ per queue + listener retry policy on all consumers; idempotency keys (attendance dedupe in subscription-service; consumer-side dedupe where re-delivery would duplicate notifications); topology-as-code from `EventChannels`; **end-to-end async test suite** (Testcontainers RabbitMQ + Awaitility): attendance→deduction→expiry-flip→notifications chain, redelivery double-deduct proof, poison message lands in DLQ.
**Acceptance:** chaos-style tests green; a PACK plan driven to exhaustion flips once, notifies once; redelivered events are no-ops. **Tag `v0.3.0-domain`.**

### Step 16 — dashboards & stats composition
**Tasks:** finalize + document the per-service stats endpoints powering every prototype dashboard: Admin KPIs (users/stats, sessions/stats, subscriptions/stats, payments/summary) + **Attention Needed** feed (expiring subs + pending change requests + recent cancellations — documented 3-call composition); Teacher profile stats (courses count via course-service `mine`, sessions-per-week via session-service); Parent/Student home (subscription hero via subscription-service, next session via sessions?scope=upcoming&size=1, attendance summary via Step 12's endpoint). Add anything a screen needs that's missing; verify each screen's data needs are answerable with ≤3 documented calls (`docs/DASHBOARDS.md`).
**Acceptance:** a scripted walkthrough (per role) fetches every number the prototype displays, via documented endpoints only.

### Step 17 — security & data completion sweep
**Tasks:** repo-wide **row-level authorization audit** (every parent/student/teacher-scoped endpoint intersects server-side; penetration-style tests: parent A requests parent B's child → 403/404, teacher A marks teacher B's session → 403, student requests another student's plan → 403); INACTIVE users rejected at login + existing tokens blacklisted on deactivation; pagination defaults/caps on all list endpoints; Spring Data auditing (`createdAt`/`updatedAt`/`createdBy`) consistently applied; secrets audit (nothing sensitive in Git; JWT dev-secret clearly dev-only).
**Acceptance:** the authz test-pack (one negative test per scoped endpoint) is green; deactivation locks a user out end-to-end.

### Step 18 — cross-cutting hardening
**Tasks:** springdoc OpenAPI on all services + aggregated export in `docs/`; uniform `ApiError` verified everywhere (contract test); resilience audit — every cross-service call behind the Step-7 gateway pattern with timeouts + breaker + 503 translation (course→user, session→course/subscription/user, subscription→user, payment→subscription/user, notification→user for broadcast); structured logging at every event publish/consume + inter-service call; actuator health/info everywhere.
**Acceptance:** service×concern checklist green; Swagger UI reachable per service; kill-a-dependency drill trips breakers (no hangs).

### Step 19 — Docker Compose & seed data · 🏁 `v0.4.0-rc`
**Tasks:** Dockerfiles (multi-stage, JDK 25) for all 9 services; `docker-compose.yml` (postgres with 5 DBs init, mongo, rabbitmq, redis + services, healthcheck-gated startup); `.env` for secrets; **seed profile**: bootstrap admin, 2 teachers (+profiles), 2 parents, 3 students (1 adult, 2 minors incl. one child with 2 guardians), 2 courses with enrollments, sessions this week, active + expiring subscriptions, sample payments + notifications — enough to walk every prototype screen; README run-recipe.
**Acceptance:** clean machine → `docker compose up` → all UP in Eureka; seeded admin logs in through the gateway; a full role walkthrough works against seed data. **Tag `v0.4.0-rc`.**

### Step 20 — acceptance, CI/CD, demo · 🏁 `v1.0.0`
**Tasks:** test-coverage pass on all business rules (the spec's §5 list, one test each, plus state machines); CI runs full suite incl. Testcontainers + async e2e; images built on `main` (GHCR); `docs/DEMO.md` — scripted end-to-end story: admin creates users/course/enrollment/subscription/sessions → teacher marks attendance (partial submit) → parent sees absence notification + attendance history → teacher requests reschedule → admin approves → parents notified → plan hits expiring-soon → parent requests renewal → admin approves + records payment → dashboards reflect it all; final README/architecture docs; `v1.0.0` tag + release notes.
**Acceptance (Definition of Done v2):** §4 checklist below fully green; demo script passes on a fresh compose-up.

---

## 4. Definition of Done — complete system

- [ ] Every capability in the RBAC matrix (§1.2) implemented and negatively tested (403s).
- [ ] Every business rule in the spec §5 (1–11) enforced with a test: subscription exclusivity (incl. EXPIRING_SOON), capacity 409, minor-requires-guardian (M:N), teacher scope, attendance window, partial submit, no-direct-teacher-mutation, notification fan-out, renewal-as-request, PRESENT-only consumption, row-level authz.
- [ ] All four state machines (Session, Subscription incl. EXPIRING_SOON, ChangeRequest, AttendanceRecord) with transition tests.
- [ ] All 9 notification triggers fire to the correct recipients; read/unread/mark APIs; broadcast; preferences.
- [ ] Every prototype screen's data needs answerable via documented endpoints (dashboards walkthrough).
- [ ] No public registration; bootstrap admin; INACTIVE lockout; no payment gateway anywhere.
- [ ] DLQ + retry + idempotency proven under redelivery.
- [ ] OpenAPI + uniform errors + pagination + audit fields everywhere.
- [ ] `docker compose up` → seeded, walkable system; CI green incl. async e2e; `v1.0.0` tagged; demo script clean.

## 5. Rework register (honesty about what v2 changes in shipped code)

| Shipped in | Change in v2 | Step |
|---|---|---|
| Step 6 user-service | synthetic-email minors → nullable email/password; single-parent column → M:N link table (V2 migration); public register removed; +profiles/status/search/me | 8 |
| Step 5 gateway | open paths: remove `/api/users/register` (login only) | 8 |
| Step 2 common | event catalogue extended (5 → 9 events); recipients-embedded pattern kept | 10–13 (as first needed) |
| Step 7 course-service | +Enrollment/roster/PATCH/teacher-scoping (additive, no schema rework) | 9 |

*(End of plan v2.0. Prior v1.0 content is superseded; git history preserves it.)*
