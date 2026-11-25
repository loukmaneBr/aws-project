# Aulara — Frontend Integration Guide

**The single source of truth for building a UI against the Aulara backend (v2.0.0).**
Everything a frontend developer needs: the auth model, every endpoint with request/response
shapes, error semantics, role permissions, state machines, and screen-by-screen recipes.

> **What changed since v1.0.0 (the original single-center prototype guide).** The backend is now a
> **multi-tenant SaaS** with a richer surface. This guide has been reconciled to that reality; §7.1–7.10
> (the operational core loop) are unchanged in shape, and new surfaces are added in §7.11–7.18:
> - **Role model v2** — the single `ADMIN` became **seven tenant roles** (`OWNER`, `ORG_ADMIN`,
>   `BRANCH_MANAGER`, `STAFF`, `TEACHER`, `PARENT`, `STUDENT`) plus an out-of-tenant `PLATFORM_ADMIN`.
>   **Throughout §7, `ADMIN` means "admin-level" = `OWNER` or `ORG_ADMIN`** (see §6).
> - **New surfaces:** org self-**signup** (§7.11), the public **school directory** (§7.12), **bulk
>   Excel/CSV import** (§7.13), the center's own **account/subscription/usage/billing** (§7.14),
>   **scheduling depth** — rooms, holidays, recurring templates, substitutions (§7.15), **receivables
>   & finance** — charges, receipts, debtors (§7.16), **data export & offboarding** (§7.17), and the
>   cross-tenant **platform console** (§7.18).
> - Each new section lists its endpoints and links to the authoritative per-domain doc for full
>   request/response shapes (to avoid drift). The core-loop sections remain fully inline.

---

## Table of contents

1. [What Aulara is](#1-what-aulara-is)
2. [What the frontend talks to](#2-what-the-frontend-talks-to)
3. [Getting a backend to develop against](#3-getting-a-backend-to-develop-against)
4. [Authentication](#4-authentication)
5. [Global conventions](#5-global-conventions)
6. [Roles & permissions matrix](#6-roles--permissions-matrix)
7. [API reference](#7-api-reference)
   - [7.1 Auth & current user](#71-auth--current-user)
   - [7.2 User management (admin)](#72-user-management-admin)
   - [7.3 User lookups](#73-user-lookups)
   - [7.4 Courses & enrollment](#74-courses--enrollment)
   - [7.5 Sessions](#75-sessions)
   - [7.6 Attendance](#76-attendance)
   - [7.7 Change requests](#77-change-requests)
   - [7.8 Subscriptions & renewals](#78-subscriptions--renewals)
   - [7.9 Payments](#79-payments)
   - [7.10 Notifications & preferences](#710-notifications--preferences)
   - [7.11 Signup & onboarding (new)](#711-signup--onboarding)
   - [7.12 Public school directory (new)](#712-public-school-directory)
   - [7.13 Bulk import — Excel/CSV (new)](#713-bulk-import--excelcsv)
   - [7.14 The center's own account: subscription, usage & billing (new)](#714-the-centers-own-account)
   - [7.15 Scheduling depth: rooms, holidays, templates, substitutions (new)](#715-scheduling-depth)
   - [7.16 Receivables & finance: charges, receipts, debtors (new)](#716-receivables--finance)
   - [7.17 Data export & offboarding (new)](#717-data-export--offboarding)
   - [7.18 Platform console — cross-tenant operator surface (new)](#718-platform-console)
8. [Notification triggers — what lands in the bell, and when](#8-notification-triggers)
9. [State machines](#9-state-machines)
10. [Building each screen](#10-building-each-screen)
11. [Gotchas & integration tips](#11-gotchas--integration-tips)

---

## 1. What Aulara is

A **multi-tenant SaaS** management platform for tutoring / language-learning centers. Many independent
centers ("organizations") each run their own isolated world inside one platform, and the platform itself
is a business those centers subscribe to.

**Tenant roles (people inside a center):**

| Role | Who they are | What they do in the UI |
|---|---|---|
| **OWNER** | The center's owner | Everything an admin does, **plus** billing/plan, appointing/managing admins, org deletion/offboarding, and data export |
| **ORG_ADMIN** | Administrators the owner appoints | Full operational control: users, courses, enrollment, sessions, subscriptions, payments, review queues, broadcasts |
| **BRANCH_MANAGER** / **STAFF** | Location manager / front desk | *Currently* operational **read** visibility (schedule & attendance), optionally branch-scoped. Broader front-desk write powers are still evolving — do not assume them |
| **TEACHER** | Instructors | See their own sessions, take attendance, request session changes, manage notification preferences |
| **PARENT** | Legal guardians | Read-only over their children (sessions, attendance, plan), request renewals, receive notifications. A parent can have several children; a child can have several guardians |
| **STUDENT** | Adult learners | Same as parent, but self-scoped. **Minor students have no login at all** — they exist only as records managed through their guardians |

> **`ADMIN` in this guide** (§7 endpoint annotations, §6 matrix) is shorthand for an **admin-level**
> caller = **`OWNER` or `ORG_ADMIN`**. Owner-only powers are called out explicitly. `BRANCH_MANAGER`/
> `STAFF` are not yet full admin writers (see §6).

**Outside any center:** a **`PLATFORM_ADMIN`** operates the cross-tenant control plane (provision centers,
plans/billing, funnel) — a separate surface (§7.18). And **unauthenticated visitors** can browse a public
school directory and start a center **signup** (§7.11–7.12).

**Core loop (the heart of the tenant product):** enrollment → session scheduling → attendance → automatic
plan deduction/expiry → parent notification. Payments are a **manual office ledger** (cash / card-at-desk /
transfer recorded by staff) — **there is no online payment flow to build**. Beyond the core loop the
backend also exposes the center's own **subscription/usage/billing** (§7.14), **scheduling depth**
(rooms, holidays, recurring templates, substitutions — §7.15), a full **receivables** money model
(charges/receipts/debtors — §7.16), **bulk import** (§7.13), and **export/offboarding** (§7.17).

---

## 2. What the frontend talks to

**One base URL: the API gateway — `http://localhost:8080`** (all examples below assume it).
The backend is 9 microservices, but that is invisible to you: every call goes to the gateway
under `/api/**`, and the gateway routes it. Never call a service port directly from the app.

```
Frontend ──HTTPS──▶ api-gateway :8080 ──▶ user / course / session / subscription / payment / notification services
```

- The gateway validates the JWT on every `/api/**` request except login.
- You **cannot** and **must not** send `X-User-Id` / `X-User-Role` headers — the gateway strips
  and rewrites them from the validated token. Identity spoofing is impossible by design.
- Machine-readable specs: every service serves OpenAPI at `/v3/api-docs` and Swagger UI at
  `/swagger-ui.html` on its own port (8081–8086) — see [API.md](API.md). Those are dev-time
  references; the app itself only ever uses `:8080`.

---

## 3. Getting a backend to develop against

```bash
git clone https://github.com/loukmaneBr/aulara && cd aulara
cp .env.example .env                # set JWT_SECRET + bootstrap admin credentials
./mvnw -B package -DskipTests
docker compose up -d --build       # 13 containers; wait until `docker compose ps` shows (healthy)
./scripts/seed-demo.sh             # optional demo dataset
```

Seeded demo accounts (password `demo1234`):

| Email | Role | Notes |
|---|---|---|
| *(your `.env` values)* | ADMIN | bootstrap admin, e.g. `admin@aulara.local` |
| `sarah@aulara.demo` | TEACHER | teaches English B2 |
| `marc@aulara.demo` | TEACHER | teaches Maths L1 |
| `karim@aulara.demo` | PARENT | guardian of Lucas & Emma |
| `lina@aulara.demo` | PARENT | second guardian of Lucas |
| `adam@aulara.demo` | STUDENT | adult, self-managed |

Useful side doors while developing: Eureka dashboard `:8761`, RabbitMQ UI `:15672`
(guest/guest), per-service Swagger `:8081–:8086`.

---

## 4. Authentication

### Login — the only public endpoint

```
POST /api/users/login
Content-Type: application/json

{ "email": "karim@aulara.demo", "password": "demo1234" }
```

**200:**
```json
{ "token": "eyJhbGciOiJIUzI1NiJ9...", "role": "PARENT", "userId": 4 }
```

**401** for a wrong password, unknown email, **or a deactivated account** — deliberately the same
generic error, never distinguish them in the UI beyond "invalid credentials".

### Using the token

Send it on every subsequent request:

```
Authorization: Bearer <token>
```

- Tokens are HS256 JWTs valid **24 hours**; there is **no refresh endpoint** — when a request
  returns 401, drop the session and send the user to login.
- `role` and `userId` from the login response are what you key the UI on; confirm/refresh the
  profile with `GET /api/users/me` (see below).
- Store the token appropriately for your stack (memory + silent re-login, or storage with the
  usual XSS caveats — the backend imposes nothing here).

### Logout

```
POST /api/users/logout        → 204
```
Revokes the current token server-side (it is blacklisted until its natural expiry). Always call
it, then clear local state.

### Session death, mid-flight

A token can become invalid **before** its 24 h are up: on logout, or **immediately when an admin
deactivates the account**. Any request may therefore return 401 at any time — treat 401 globally
as "session over, go to login".

### Registration: a center signs up; end-users do not self-register

There are **two** distinct things people call "sign up", and only one is public:

- **A whole center signs up** (public, self-service) via the **signup funnel** — `POST /api/signup` →
  email verification → the org goes live on a trial. This is the `OWNER`-creating flow (§7.11). A login
  screen for the tenant app *may* offer a "Create a center" link to this funnel.
- **End-users inside a center** (teachers, staff, parents, adult students) are **never** self-registered —
  they are created by an admin (`POST /api/users`) or **bulk-imported** from a spreadsheet (§7.13). There
  is no per-user sign-up link.

The **very first center** (org #1, the pre-existing single tenant) still seeds its first admin from the
backend's environment (`AULARA_BOOTSTRAP_ADMIN_*`).

---

## 5. Global conventions

### 5.1 Error envelope — identical across all services

Every non-2xx response (except the rare unmapped 500) has this shape:

```json
{
  "timestamp": "2026-07-10T14:03:22.123",
  "status": 409,
  "message": "Student 6 already has an active or expiring subscription",
  "path": "/api/subscriptions",
  "fieldErrors": []
}
```

Validation failures (400) fill `fieldErrors`:

```json
{
  "timestamp": "...", "status": 400, "message": "Validation failed", "path": "/api/courses",
  "fieldErrors": [ { "field": "capacity", "message": "must be greater than or equal to 1" } ]
}
```

`message` is human-readable and safe to surface in a toast.

### 5.2 Status codes and what to do with them

| Code | Meaning here | UI reaction |
|---|---|---|
| 200 / 201 / 202 / 204 | OK / created / **accepted for review** (renewals) / done-no-body | proceed |
| 400 | Invalid input or a business precondition ("not a TEACHER", "before session start", "audience empty") | show `message` / `fieldErrors` inline |
| 401 | Token missing / invalid / expired / revoked / user deactivated (from the **gateway**) | end session → login |
| 403 | Authenticated but not allowed: wrong role, or **row-level scope** (someone else's child/session/notification) | hide or "not allowed" state; if it appears unexpectedly, it's a UI bug showing a forbidden action |
| 404 | Entity doesn't exist (also: student has **no subscription yet**) | empty/rich "not found" state |
| 409 | State conflict: duplicate email, second live plan, course full, already enrolled, session not PLANNED, request already decided | show `message`; usually refresh the entity |
| 503 | A downstream service is unavailable (circuit breaker) — transient | toast + retry affordance; safe to retry |

### 5.3 Pagination envelope

Paginated endpoints (marked **[paged]** below) take `page` (0-based, default 0) and `size`
(default 20, **max 100**) and return:

```json
{ "content": [ ... ], "page": 0, "size": 20, "totalElements": 42, "totalPages": 3 }
```

Endpoints without `[paged]` return plain JSON arrays (they are domain-bounded; the session list
is additionally capped at 500 rows server-side).

### 5.4 Data formats

| Kind | Format | Example |
|---|---|---|
| ids | number (long) — **except notification ids, which are strings** | `42`, `"66e0c1..."` |
| date | ISO `yyyy-MM-dd` | `"2026-07-10"` |
| date-time | ISO local, **no timezone** — server-local time | `"2026-07-10T18:00:00"` |
| month param | `yyyy-MM` | `?month=2026-07` |
| money | decimal number, 2dp | `150.00` |
| enums | UPPER_SNAKE strings | `"EXPIRING_SOON"` |

Treat all timestamps as the center's local wall-clock time; do not convert.

### 5.5 Master enum list

| Enum | Values |
|---|---|
| Role (tenant) | `OWNER` `ORG_ADMIN` `BRANCH_MANAGER` `STAFF` `TEACHER` `PARENT` `STUDENT` — plus `PLATFORM_ADMIN` (a platform-token role, **outside** tenant RBAC; §7.18) |
| UserStatus | `ACTIVE` `INACTIVE` |
| StudentType | `MINOR` `ADULT` |
| SessionStatus | `PLANNED` `COMPLETED` `CANCELLED` `RESCHEDULED` |
| AttendanceStatus | `PRESENT` `ABSENT` `LATE` (or `null` = unmarked) |
| ChangeRequestType | `CANCEL` `RESCHEDULE` `SUBSTITUTION` |
| ChangeRequestStatus / RenewalStatus | `PENDING` `APPROVED` `REJECTED` |
| SubscriptionType | `PACK` `MONTHLY` |
| SubscriptionStatus (student plan) | `ACTIVE` `EXPIRING_SOON` `EXPIRED` |
| PaymentMethod | `CASH` `CARD` `TRANSFER` (CARD = card at the desk, not online) |
| NotificationType | `INFO` `ALERT` `WARNING` |
| RelatedEntityType | `SESSION` `SUBSCRIPTION` `PAYMENT` `CHANGE_REQUEST` `BROADCAST` `CHARGE` |
| OrganizationStatus (the center's lifecycle) | `PENDING_VERIFICATION` `TRIAL` `ACTIVE` `PAST_DUE` `SUSPENDED` `ARCHIVED` |
| SaasSubscriptionStatus (center → Aulara, §7.14) | `TRIALING` `ACTIVE` `PAST_DUE` `SUSPENDED` `CANCELLED` |
| InvoiceStatus (§7.18) | `DRAFT` `ISSUED` `PAID` `VOID` |
| ImportStatus (§7.13) | `PREVIEWED` `COMMITTED` `FAILED` `EXPIRED` |
| ImportRowStatus (§7.13) | `VALID` `INVALID` `DUPLICATE` |

### 5.6 CORS

The gateway currently sends **no CORS headers**. For browser development, proxy `/api` through
your dev server (Vite `server.proxy`, webpack `devServer.proxy`, Next.js rewrites) to
`http://localhost:8080`. For a deployed SPA on a different origin, CORS must be enabled at the
gateway first — raise it with the backend before relying on cross-origin calls.

---

## 6. Roles & permissions matrix

"Own" is enforced **server-side** on every request (row-level): a parent can only ever read their own
children's data, a teacher only their own sessions, a student only themselves. Sending someone else's id
in your **own** org returns **403**; anything in **another tenant** returns **404** (existence is never
revealed across centers). Never rely on hiding buttons alone, and never expect to bypass it.

> **How to read the `ADMIN` column.** It means an **admin-level** caller = **`OWNER` or `ORG_ADMIN`**
> (server gate `requireAdmin()`). A few capabilities below are **`OWNER`-only** (server gate
> `requireOwner()`), flagged inline. **`BRANCH_MANAGER`/`STAFF`** currently get the **read** rows for
> schedule & attendance but not the admin writes. **`PLATFORM_ADMIN`** is outside this matrix (§7.18).
> The complete seven-role capability table is in [PERMISSIONS.md](PERMISSIONS.md).

| Capability | ADMIN (OWNER/ORG_ADMIN) | TEACHER | PARENT | STUDENT |
|---|:-:|:-:|:-:|:-:|
| Create/edit/deactivate users, search users | ✅ | — | — | — |
| Courses: create / edit / enroll / withdraw | ✅ | — | — | — |
| Courses: read | ✅ all | own (`?mine=true`) + any by id | any by id | any by id |
| Course roster | ✅ | own courses | — | — |
| Sessions: create / cancel / reschedule directly | ✅ | — | — | — |
| Sessions: list & detail | all | own | own children's | own |
| Attendance: view sheet | ✅ | own sessions | — | — |
| Attendance: mark & submit | — | own sessions | — | — |
| Attendance history & rate of a student | ✅ | — | own children | self |
| Change requests: file | — | own sessions | — | — |
| Change requests: queue / approve / reject | ✅ | — | — | — |
| Subscriptions: create / list all / stats | ✅ | — | — | — |
| Subscription of a student: read | ✅ | — | own children | self |
| Renewal: immediate | ✅ | — | — | — |
| Renewal: request (→ admin approval) | — | — | own children | self |
| Renewal queue: approve / reject | ✅ | — | — | — |
| Payments (everything) | ✅ | — | — | — |
| Notifications: own list / read / read-all / prefs | ✅ | ✅ | ✅ | ✅ |
| Notifications: broadcast | ✅ | — | — | — |
| Dashboard stats (`users/sessions/subscriptions/stats`, `payments/summary`) | ✅ | `my-stats` only | — | — |

---

## 7. API reference

Notation: `!` = required. Roles in **bold** are enforced server-side. All paths relative to the
gateway. Everything needs `Authorization: Bearer <token>` unless marked *public*.

### 7.1 Auth & current user

#### `POST /api/users/login` — *public*
Body `{ email!, password! }` → **200** `{ token, role, userId }` · **401** invalid credentials
(also covers deactivated accounts).

#### `POST /api/users/logout` — any authenticated
→ **204**. Token revoked.

#### `GET /api/users/me` — any authenticated
Role-aware profile. Null sections are **omitted** from the JSON.

```json
// PARENT example
{
  "id": 4, "name": "Karim Parent", "email": "karim@aulara.demo", "phone": "0633333333",
  "role": "PARENT", "status": "ACTIVE",
  "children": [
    { "studentId": 6, "name": "Lucas", "type": "MINOR", "dateOfBirth": "2015-03-10" },
    { "studentId": 7, "name": "Emma",  "type": "MINOR", "dateOfBirth": "2013-09-22" }
  ]
}
// TEACHER gets "subjectArea"; a MINOR student record carries "guardians": [...]
// STUDENT gets "studentType" + "dateOfBirth"; ADMIN gets just the base fields
```

### 7.2 User management (admin)

#### `POST /api/users` — **ADMIN**
```json
{
  "name": "!", "email": "?", "password": "?", "phone": "?",
  "role": "! ADMIN|TEACHER|PARENT|STUDENT",
  "studentType": "MINOR|ADULT — required iff role=STUDENT",
  "dateOfBirth": "yyyy-MM-dd — students only, optional",
  "subjectArea": "TEACHER only, optional",
  "guardianUserIds": [4, 5]
}
```
Conditional rules (the "New User" drawer logic):
- role `STUDENT` **requires** `studentType`.
- `MINOR` **forbids** email/password (minors never log in) and **requires ≥1** `guardianUserIds`,
  each an existing **active PARENT**. Links are created atomically.
- Every other case (ADMIN/TEACHER/PARENT/adult STUDENT) **requires** email + password.
- `subjectArea` only with TEACHER; `guardianUserIds` only with MINOR — else 400.

→ **201** `UserDetailResponse` (same shape as `/me`) · **400** rule violations · **409** duplicate email.

#### `PATCH /api/users/{id}` — **ADMIN**
Partial: `{ name?, email?, phone?, subjectArea?, dateOfBirth? }` — only non-null fields applied.
`subjectArea` on a non-teacher / `dateOfBirth` on a non-student / adding an email to a minor → 400.
→ **200** detail · **404** · **409** email taken.

#### `DELETE /api/users/{id}` — **ADMIN**
Soft-deactivate (status → `INACTIVE`) → **204**. The user's existing tokens die **immediately**
(their next request 401s) and they can no longer log in. There is no reactivation endpoint in v1.

#### `GET /api/users?role=&q=&page=&size=` — **ADMIN** [paged]
`q` searches name and email, case-insensitive contains. Sorted by name.
Items: `{ id, name, email, phone, role, status }` (email/phone may be null for minors).

#### `GET /api/users/stats` — **ADMIN**
```json
{ "activeStudents": 3, "countsByRole": { "ADMIN": 1, "TEACHER": 2, "PARENT": 2, "STUDENT": 3 } }
```

### 7.3 User lookups

#### `GET /api/users/{id}` — any authenticated
`{ id, name, email, phone, role, status }`.

#### `GET /api/users/parents/{parentId}/children` — **ADMIN** or **that PARENT**
`[ { studentId, name, type, dateOfBirth } ]` — the child-switcher data (also in `/me`).

#### `GET /api/users/students/{studentId}/guardians` — any authenticated
`[ { userId, name, email, phone } ]`.

#### `GET /api/users/students/{studentId}/parent` — any authenticated
`{ studentId, recipientIds: [4,5] }` — notification recipients (guardians for a minor, self for
an adult). Mostly backend-internal; rarely needed by a UI.

#### `GET /api/users/ids?role=` — internal audience resolution; not for UI use.

### 7.4 Courses & enrollment

`CourseResponse` (everywhere): `{ id, name, level, capacity, teacherId, enrolledCount }` —
`enrolledCount`/`capacity` drives the usage bar (amber near full, red at full is a UI concern).

#### `POST /api/courses` — **ADMIN**
`{ name!, level!, capacity! ≥1, teacherId! }` → **201** · **404** teacher doesn't exist ·
**400** the user exists but isn't a TEACHER.

#### `PATCH /api/courses/{id}` — **ADMIN**
Partial `{ name?, level?, capacity?, teacherId? }`; a changed teacher is re-validated. → **200**.

#### `GET /api/courses/{id}` — token required at the gateway
Single course.

#### `GET /api/courses?mine=true|false` — any authenticated
Plain array. `mine=true` is **TEACHER-only** and returns the caller's courses (profile stats:
courses count = length; students taught ≈ Σ `enrolledCount`).

#### `POST /api/courses/{courseId}/enrollments` — **ADMIN**
`{ studentId! }` → **201** (empty body) · **400** user isn't a STUDENT · **409** already enrolled
**or course full** (`message` says which) · **404** course/student.

#### `DELETE /api/courses/{courseId}/enrollments/{studentId}` — **ADMIN**
→ **204** (enrollment → WITHDRAWN, seat freed) · **404** no active enrollment.

#### `GET /api/courses/{courseId}/roster` — **ADMIN** or the course's **TEACHER**
`[ { studentId, name, enrolledAt } ]`.

#### `GET /api/students/{studentId}/courses` — **ADMIN** | that **STUDENT** | a guardian **PARENT**
`[ CourseResponse ]` — a student's active courses (used to filter sessions per child).

*(`/roster-ids`, `/course-ids` are service-internal.)*

### 7.5 Sessions

`SessionResponse`: `{ id, courseId, courseName?, teacherId, startTime, endTime, status,
supersededBySessionId? }` — `courseName` is filled on single-session reads; null fields omitted.

#### `POST /api/sessions` — **ADMIN**
`{ courseId!, startTime!, endTime? }` (`endTime` defaults to +1 h). The **teacher is auto-assigned
from the course** — don't offer a teacher picker, show it read-only. Past `startTime` is allowed
(admin backfill). → **201** · **400** end ≤ start · **404** course.
Side effect: the teacher gets a "New session assigned" notification.

#### `GET /api/sessions?scope=&status=&courseId=` — any authenticated
Plain array, sorted by `startTime` ascending (cap 500). **Automatically scoped by role**: admins
see everything, teachers their own, students their enrolled courses', parents their children's.
- `scope`: `today` | `upcoming` (from tomorrow) | `past` (before today) | omit = all
- `status`: any `SessionStatus` · `courseId`: filter to one course

For a parent's per-child view: fetch the child's course ids
(`GET /api/students/{childId}/courses`) once and filter the session list client-side by `courseId`.

#### `GET /api/sessions/{id}` — any authenticated (row-level scoped)
**403** if the session isn't in the caller's slice.

#### `POST /api/sessions/{id}/cancel` — **ADMIN**
→ **200** (status `CANCELLED`) · **409** if not PLANNED. Families + teacher get notified.
The UI should show Cancel/Reschedule only on PLANNED sessions — a 409 means the row was stale.

#### `POST /api/sessions/{id}/reschedule` — **ADMIN**
`{ newStartTime!, newEndTime? }` → **200 returns the NEW session** (a fresh PLANNED row).
The old session becomes `RESCHEDULED` with `supersededBySessionId` pointing at the new one —
in lists, render RESCHEDULED rows as struck-through/linked to their replacement.

#### `GET /api/sessions/stats` — **ADMIN**
`{ "sessionsToday": 1, "pendingChangeRequests": 0 }`.

#### `GET /api/sessions/my-stats` — **TEACHER**
`{ "sessionsThisWeek": 4 }` (Monday-anchored week).

### 7.6 Attendance

The teacher's critical flow. `AttendanceView` (returned by all three session-attendance calls):

```json
{
  "sessionId": 12, "sessionStatus": "PLANNED",
  "totalStudents": 3, "markedCount": 1,
  "entries": [
    { "studentId": 6, "name": "Lucas", "status": "PRESENT" },
    { "studentId": 7, "name": "Emma",  "status": null },
    { "studentId": 8, "name": "Adam Adult", "status": null }
  ]
}
```
`markedCount/totalStudents` is the live "1 of 3 marked" counter + progress bar.

#### `GET /api/sessions/{sessionId}/attendance` — owning **TEACHER** or **ADMIN** (view only)

#### `PUT /api/sessions/{sessionId}/attendance` — owning **TEACHER** only
```json
{ "marks": [ { "studentId": 6, "status": "PRESENT" }, { "studentId": 7, "status": "ABSENT" } ] }
```
Bulk upsert — send only what changed; re-marking (tapping another state) is fine. Returns the
updated `AttendanceView`. Errors to design for:
- **409** session isn't PLANNED (already submitted/cancelled) — lock the screen
- **400** before the session's `startTime` — disable marking until start
- **400** a student isn't on the roster
- **403** that student has **no active subscription** — surface per-student ("subscription
  expired — attendance blocked"), let the teacher continue with the others

#### `POST /api/sessions/{sessionId}/attendance/submit` — owning **TEACHER**
Finalizes. **Partial submission is allowed** — if some students are unmarked, show the
"Submit anyway / Keep marking" confirm, then call this. Session → `COMPLETED`, records lock
(further PUTs → 409). Side effects: each PRESENT deducts one session from that student's pack;
each ABSENT alerts the family.

#### `GET /api/attendance/students/{studentId}/summary` — **ADMIN** | self | guardian
```json
{ "studentId": 6, "present": 8, "absent": 1, "late": 1, "totalMarked": 10, "attendanceRate": 0.9 }
```
Rate ∈ [0,1], PRESENT+LATE count as attended. Multiply by 100 for the % display.

#### `GET /api/attendance/students/{studentId}` — **ADMIN** | self | guardian
`[ { sessionId, status, markedAt } ]`, newest first — join with the past-sessions list by
`sessionId` to render the Present/Absent/Late badges.

### 7.7 Change requests

Teachers never mutate sessions; they file requests the admin decides. `ChangeRequestResponse`:
`{ id, sessionId, requestedByUserId, type, proposedStartTime, note, status, createdAt }`.

#### `POST /api/sessions/{sessionId}/change-requests` — the session's **TEACHER**
`{ type! CANCEL|RESCHEDULE, proposedStartTime — required iff RESCHEDULE, note? }`
→ **201** (PENDING) · **400** missing proposedStartTime · **409** session not PLANNED ·
**403** not the session's teacher.

#### `GET /api/change-requests?status=` — **ADMIN**
Plain array. `status=PENDING` = the review queue (oldest first); omit for full history (newest first).

#### `POST /api/change-requests/{id}/approve` — **ADMIN**
Applies the cancel/reschedule exactly as a direct admin action (all notifications fire, including
"approved" to the teacher) → **200** · **409** already decided.

#### `POST /api/change-requests/{id}/reject` — **ADMIN**
Session untouched; teacher notified → **200** · **409** already decided.

### 7.8 Subscriptions & renewals

`SubscriptionResponse`:
```json
{
  "id": 1, "studentId": 6, "type": "PACK",
  "totalSessions": 10, "usedSessions": 1, "sessionsLeft": 9,
  "startDate": "2026-07-10", "endDate": "2026-08-09",
  "price": 150.00, "status": "ACTIVE"
}
```
`status` is **server-derived and always fresh on read**: `EXPIRED` when past `endDate` **or**
sessions exhausted; `EXPIRING_SOON` when ≤ 3 days left **or** ≤ 2 sessions left. Drive the
renewal banner and the amber/red badges purely from this field.

#### `POST /api/subscriptions` — **ADMIN**
`{ studentId!, type! PACK|MONTHLY, totalSessions! ≥1, startDate!, endDate! > startDate, price! ≥0 }`
→ **201** · **409 one live plan per student** (an ACTIVE or EXPIRING_SOON plan exists — the "New
Subscription" drawer should surface this as the inline blocking warning) · **404** student ·
**400** dates.

#### `GET /api/subscriptions/student/{studentId}` — **ADMIN** | self | guardian
The student's current (latest) plan — **the subscription hero card**. **404 = the student has no
plan yet** (render an empty state, not an error).

#### `GET /api/subscriptions/{id}` — **ADMIN** | the plan's student | a guardian

#### `GET /api/subscriptions?status=&page=&size=` — **ADMIN** [paged]
All plans, newest first — the admin Subscriptions table.

#### `GET /api/subscriptions/stats` — **ADMIN**
```json
{ "activeCount": 3, "expiringSoonCount": 1,
  "expiringSoon": [ { "subscriptionId": 2, "studentId": 7, "endDate": "2026-07-12", "sessionsLeft": 1 } ] }
```
The KPI card + the "Renew" entries of the Attention Needed feed.

#### `POST /api/subscriptions/{id}/renew` — role-dependent behavior ⚠️
- **ADMIN** → **200** with the **new** `SubscriptionResponse` (old plan retired, history kept).
- **PARENT** (guardian of the plan's student) or **STUDENT** (own plan) → **202** with a
  `RenewalRequestResponse` `{ id, subscriptionId, studentId, requestedByUserId, status: "PENDING",
  createdAt }` — show "the center will confirm shortly". **409** if a request is already pending.
- **TEACHER** → 403. Non-guardian parent / other student → 403.

#### `GET /api/renewal-requests?status=` — **ADMIN**
The renewal review queue (same shape as above).

#### `POST /api/renewal-requests/{id}/approve` — **ADMIN**
→ **200** new `SubscriptionResponse`; requester gets a "Renewal approved" notification ·
**409** already decided.

#### `POST /api/renewal-requests/{id}/reject` — **ADMIN**
→ **200** the request (REJECTED); requester notified.

### 7.9 Payments — all **ADMIN**

`PaymentResponse`: `{ id, subscriptionId, studentId, amount, method, paidAt, recordedByUserId }`.

#### `POST /api/payments`
`{ subscriptionId!, studentId!, amount! ≥0.01, method! CASH|CARD|TRANSFER, paidAt? = today }`
→ **201** · **400** the subscription doesn't belong to that student (drawer should auto-fill the
student from the chosen subscription to avoid this) · **404** subscription/student.

#### `GET /api/payments?studentId=&from=&to=&page=&size=` [paged]
Filterable ledger, newest first. `from`/`to` are `yyyy-MM-dd` on `paidAt`.

#### `GET /api/payments/{id}`

#### `GET /api/payments/summary?month=yyyy-MM`
`{ "month": "2026-07", "totalCollected": 150.00, "paymentCount": 1 }` — the summary strip;
omit `month` for the current month.

### 7.10 Notifications & preferences — every role, self-scoped

`NotificationResponse`:
```json
{
  "id": "66e0c1f2ab34cd56ef789012",
  "type": "ALERT",
  "title": "Absence recorded",
  "message": "The student was marked absent for today's session.",
  "relatedEntityType": "SESSION", "relatedEntityId": 12,
  "read": false, "createdAt": "2026-07-10T18:45:12.001"
}
```
Use `relatedEntityType`+`relatedEntityId` to deep-link (e.g. SESSION → session detail).
**Notification ids are strings**, not numbers.

#### `GET /api/notifications?unread=&page=&size=` [paged] — newest first; `unread=true` filters.
#### `GET /api/notifications/unread-count` → `{ "unread": 3 }` — **the bell badge.** Poll it
(e.g. every 30–60 s) — there is no websocket/SSE channel in v1.
#### `POST /api/notifications/{id}/read` → `{ "read": true }` · **403** someone else's · **404**.
#### `POST /api/notifications/read-all` → `{ "updated": 2 }`.

#### `POST /api/notifications/broadcast` — **ADMIN**
```json
{ "all": true, "title": "Center closed Friday", "message": "National holiday." }
// or targeted:
{ "roles": ["PARENT","STUDENT"], "userIds": [42], "type": "WARNING", "title": "...", "message": "..." }
```
Audience = `all` **or** union of `roles` + `userIds`; `type` defaults to INFO.
→ **200** `{ "recipients": 27 }` · **400** empty audience · **503** if user-service is down.

#### `GET /api/notifications/preferences` / `PUT /api/notifications/preferences`
`{ userId, pushEnabled, emailEnabled, attendanceReminders }` — the teacher-profile toggles
(default all `true`). PUT is partial: send only the toggles being changed. Preferences suppress
*delivery* only; the in-app list always receives everything.

---

### 7.11 Signup & onboarding

**Public, throttled** (no token). How a whole **center** joins the platform. Detail + error semantics:
[SIGNUP.md](SIGNUP.md).

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/signup` | Start: `{name, slug, timezone, ownerName, ownerEmail, ownerPassword}` → **202**; creates a `PENDING_VERIFICATION` org and emails a verification link. Enumeration-safe; a taken slug is a 409. |
| `POST` | `/api/signup/verify` | `{token}` → activates the org (**TRIAL**) and enables the owner's login. |
| `POST` | `/api/signup/resend` | `{slug}` → re-sends verification. Always **202** (never reveals whether the slug exists). |

### 7.12 Public school directory

**Public** (no token). The unauthenticated discovery surface. Opt-in and private by default. Detail:
[PUBLIC_DIRECTORY.md](PUBLIC_DIRECTORY.md).

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/public/schools?q=&city=&page=&size=` | Search/filter/paginate listed schools → `{slug, name, city, timezone}`. Size capped at 50. |
| `GET` | `/api/public/schools/{slug}` | One school's public profile → `{slug, name, city, timezone, description}`, or **404** if unknown/private. |

A center turns its listing on and curates it via `PATCH /api/organization` (§7.14): `publicListed`,
`publicCity`, `publicDescription`.

### 7.13 Bulk import — Excel/CSV

**ADMIN.** Onboard personnel from a spreadsheet with a **preview → explicit confirm** flow (never
auto-commits). Detail + validation rules: [IMPORT.md](IMPORT.md).

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/users/imports` (`multipart/form-data`, part `file`, `?type=STAFF`) | Upload `.xlsx`/`.csv` → **201** preview `{jobId, counts{total,valid,invalid,duplicate}, rows[]}`. Nothing is written yet. |
| `GET` | `/api/users/imports/{jobId}` | Re-fetch the preview. |
| `POST` | `/api/users/imports/{jobId}/confirm` | Create the valid rows in **one transaction** (all-or-nothing) → `{created, skipped}`. |
| `GET` | `/api/users/imports?page=&size=` | Import history. |

`STAFF` type = roles TEACHER / STAFF / BRANCH_MANAGER. Columns: `name`, `email`, `role` (required),
`phone`, `subjectArea` (optional). Imported people get a generated password and use **Forgot password**.

### 7.14 The center's own account

The center managing **itself** — its profile, branches, public listing, and its **own subscription to
Aulara** (distinct from the money it collects from families, §7.16). Detail:
[COMMERCIAL.md](COMMERCIAL.md), [ENTITLEMENTS.md](ENTITLEMENTS.md).

| Method | Path | Role | Purpose |
|---|---|---|---|
| `GET` | `/api/organization` | any authenticated | The center: name, timezone, branches, and its public-listing settings. |
| `PATCH` | `/api/organization` | **ADMIN** | Update name/timezone and public-directory opt-in (`publicListed`, `publicCity`, `publicDescription`). |
| `GET` | `/api/organization/subscription` | **OWNER** | The center's SaaS plan/standing (trial/active/past-due/suspended). |
| `GET` | `/api/organization/usage` | **ADMIN** | Active students **used vs. allowed** — the growth gate. |
| `GET`/`POST` | `/api/organization/branches` | read: any auth · create: **ADMIN** | List / create branches. |
| `PUT` | `/api/organization/branches/{branchId}` | **ADMIN** | Update a branch. |

**Growth gate (important UX):** enrolling/activating a student beyond `usage.allowed` is **blocked** with
an "upgrade required" signal — a hard stop, not a warning. Surface it as an upgrade prompt for the owner.

### 7.15 Scheduling depth

Beyond the basic sessions of §7.5. **ADMIN** unless noted. Detail: [SCHEDULING.md](SCHEDULING.md).

| Path group | Purpose |
|---|---|
| `/api/rooms` | Branch-scoped rooms (CRUD); used for room conflict checks. |
| `/api/holidays` | The org holiday calendar; generation skips holidays. |
| `/api/schedule-templates` | Recurring weekly class patterns. |
| `/api/generation` | Materialize sessions from templates (on-demand + scheduled), with a generation ledger. |
| `/api/sessions/*` (substitution & make-up) | Teacher substitution and make-up chains; changes notify affected families. |

**Conflicts are actionable:** creating/rescheduling a session that double-books a teacher or room, or lands
on a holiday, returns a **409 with the clashing detail** — show what conflicts and when, offer another slot.

### 7.16 Receivables & finance

The **family-facing** money model that surrounds §7.9 Payments: what is owed, what was paid, and the
paperwork. **ADMIN** for writes; a family sees its own balance. Detail: [RECEIVABLES.md](RECEIVABLES.md),
[FINANCE.md](FINANCE.md).

| Path group | Purpose |
|---|---|
| `/api/charges` | Issue charges (registration/tuition/pack), discounts, installment plans, **void** (never edit). |
| `/api/receivables` | Derived balances; a payment (§7.9) is **allocated** against outstanding charges. |
| `/api/receipts` | Immutable, gap-averse receipts — one per payment. |
| `/api/finance` (+ `/api/finance/audit`) | Collected vs. outstanding summaries, debtors. |

> Keep this **separate** from the center's own SaaS bill (§7.14). They are two different "moneys".

### 7.17 Data export & offboarding

**OWNER-only.** Data portability and clean exit. Detail: [DATA_PROTECTION.md](DATA_PROTECTION.md),
[OFFBOARDING.md](OFFBOARDING.md).

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/organization/export` | A complete cross-service **JSON** bundle of the org's data (portability). *Not* a spreadsheet. |
| `POST` | `/api/organization/offboard` | Request offboarding — **dual-control**: the platform confirms, then the org is archived and purged with zero residue. |

### 7.18 Platform console

**`PLATFORM_ADMIN` only** — the cross-tenant operator surface, **outside** tenant auth (a platform token
carries no org). Likely a **separate operator experience**, not part of the tenant app. Detail:
[COMMERCIAL.md](COMMERCIAL.md).

| Path | Purpose |
|---|---|
| `POST /api/platform/login` | Mint a platform token. |
| `/api/platform/organizations` (+ `/{id}`, `/{id}/status`) | Provision / list / get centers; change lifecycle status. |
| `/api/platform/organizations/{id}/subscription` (+ `/band`, `/suspend`, `/restore`, `/cancel`) | The center's commercial lifecycle. |
| `/api/platform/organizations/{id}/invoices` (+ `/{invoiceId}/issue|pay|void`) | Manual invoices (settled out-of-band). |

---

## 8. Notification triggers

What the bell receives, per role — useful for empty states, icon choice (type → color), and QA:

| Event | Recipients | Type | relatedEntityType |
|---|---|---|---|
| Student marked **ABSENT** (on attendance submit) | the student's guardians / adult student | ALERT | SESSION |
| New session scheduled | the course's teacher | INFO | SESSION |
| Session cancelled | enrolled students' families + the teacher | INFO | SESSION |
| Session rescheduled | enrolled students' families + the teacher | INFO | SESSION |
| Change request approved / rejected | the requesting teacher | INFO / WARNING | CHANGE_REQUEST |
| Subscription **expiring soon** | family + all admins | WARNING | SUBSCRIPTION |
| Subscription **expired** | family + all admins | WARNING | SUBSCRIPTION |
| Renewal requested | all admins | INFO | SUBSCRIPTION |
| Renewal approved / rejected | the requester | INFO / WARNING | SUBSCRIPTION |
| Payment recorded | payer's family + all admins | INFO | PAYMENT |
| Admin broadcast | chosen audience | INFO (default) | BROADCAST |

PRESENT and LATE do **not** notify anyone. Notifications are asynchronous — they typically land
within a second, but design for eventual arrival, not for an immediate response to your action.

---

## 9. State machines

Render these transitions; the backend enforces them (violations → 409).

**Session**
```
PLANNED ──attendance submitted──▶ COMPLETED                      (terminal)
PLANNED ──admin cancel / approved CANCEL request──▶ CANCELLED    (terminal)
PLANNED ──admin/approved reschedule──▶ RESCHEDULED ··▶ points to a NEW PLANNED session
                                                       via supersededBySessionId (terminal)
```
Only PLANNED sessions get action buttons (cancel / reschedule / mark attendance / request change).

**Subscription** (derived, read-only)
```
ACTIVE ──(≤3 days or ≤2 sessions left)──▶ EXPIRING_SOON ──(date passed or sessions exhausted)──▶ EXPIRED
```
EXPIRED is terminal — renewal creates a **new** subscription (new id), never resurrects the old.

**ChangeRequest / RenewalRequest**: `PENDING → APPROVED | REJECTED` (terminal).

**AttendanceRecord**: `null → PRESENT | ABSENT | LATE`, freely re-markable **until** the session
is COMPLETED, then read-only forever.

---

## 10. Building each screen

Condensed per-screen recipes (the full mapping with the prototype's widget-by-widget detail
lives in [DASHBOARDS.md](DASHBOARDS.md); this is the practical version).

### Admin
| Screen | Calls |
|---|---|
| Dashboard | `users/stats` + `sessions/stats` + `subscriptions/stats` + `payments/summary`; Today list: `sessions?scope=today`; Attention feed: `subscriptions/stats.expiringSoon` + `change-requests?status=PENDING` + `sessions?scope=today&status=CANCELLED` |
| Users | `GET /api/users?role=&q=&page=` · create/edit/deactivate per §7.2 |
| Courses | `GET /api/courses` (usage bar from `enrolledCount/capacity`) · roster · enroll/withdraw |
| Sessions | `sessions?scope=…` grouped Today/Upcoming/Past · detail → cancel/reschedule on PLANNED |
| Subscriptions | `subscriptions?page=` table · create (handle the 409 inline warning) · renewal queue |
| Payments | `payments/summary` strip + `payments?…` table + record drawer |
| Notifications | shared bell pattern (§7.10) + broadcast composer |

### Teacher
| Screen | Calls |
|---|---|
| My Sessions | `sessions?scope=…` (auto-scoped) · "Report a change" → `POST …/change-requests` |
| Attendance | picker: `sessions?scope=today` (PLANNED, started) → `GET …/attendance` → `PUT` per tap → `POST …/submit` (confirm if `markedCount < totalStudents`) |
| Profile | `users/me` + `courses?mine=true` + `sessions/my-stats` + notification preferences |

### Parent
| Screen | Calls |
|---|---|
| Child switcher | `users/me.children` — persist selected child |
| Home | `subscriptions/student/{childId}` (hero + renewal banner from `status`) · next session: `sessions?scope=upcoming` filtered by the child's `students/{childId}/courses` · `attendance/students/{childId}/summary` |
| Sessions | `sessions?scope=upcoming|past` filtered per child; past badges joined from `attendance/students/{childId}` |
| Subscription | `subscriptions/student/{childId}` + Renew → `POST subscriptions/{id}/renew` (expect **202**) |

### Student (adult)
Same as Parent without the switcher, using the logged-in `userId` as the student id everywhere.

### Login (all)
`POST login` → route by `role`. 401 = generic "invalid credentials". A tenant login screen *may* link to
the **center signup** funnel (§7.11); there is no per-user sign-up.

### Not yet in the prototype's screen map (v2 surfaces — design still open)
The recipes above cover the single-center **core loop** only. The following v2 surfaces have working APIs
but **no prototype screens** — they are design opportunities, not prescribed layouts: center **signup**
(§7.11), the public **directory** (§7.12), **bulk import** review/confirm (§7.13), the center's
**account/usage/billing** and the **upgrade-required** gate (§7.14), **scheduling depth** — templates,
generation, rooms, holidays, substitutions (§7.15), the **charges/receipts/debtors** money layer (§7.16),
**export/offboarding** (§7.17), and the **platform console** (§7.18). See
[product-context.md](product-context.md) for the product framing a designer should start from.

---

## 11. Gotchas & integration tips

1. **`POST /subscriptions/{id}/renew` returns different codes by role** — 200 + subscription for
   admins, **202 + renewal request** for parents/students. Branch on the status code.
2. **404 on `subscriptions/student/{id}` is a normal state** ("no plan yet"), not an error.
3. **Reschedule returns the *new* session** — update your list by marking the old id RESCHEDULED
   and inserting the returned row; `supersededBySessionId` on the old row links them.
4. **Attendance marking gates**: not before `startTime` (400), only while PLANNED (409), only
   roster students (400), only with a live plan (403 per student). Build the roster screen to
   absorb per-student failures without losing the teacher's other marks.
5. **Only PRESENT consumes a pack session** — after submitting attendance, a parent's
   `sessionsLeft` may drop; refetch the hero card when relevant.
6. **Minors never log in** — don't build flows that assume every student authenticates. Minor
   `email`/`phone` are null.
7. **The bell is polled** (`unread-count`), no push channel in v1. Poll gently (30–60 s).
8. **Notification ids are strings**; every other id is a number.
9. **Times are timezone-less local** wall-clock strings — display as-is.
10. **Session list is capped at 500** and unpaginated; always narrow with `scope`/`courseId`.
11. **401 vs 403**: 401 = session over (token invalid/revoked/user deactivated) → login;
    403 = logged in but not allowed → scope/role issue, never retry with the same identity.
12. **After 409 conflicts, refetch** — the entity moved under you (someone submitted attendance,
    decided the request, filled the course…).
13. **503 = transient** (a service is restarting / circuit open). Retry with backoff is safe —
    every mutating endpoint is either idempotent-on-conflict (409 on repeat) or safe to re-attempt.
14. **CORS is not configured** — use a dev proxy (see §5.6).
15. Right after a fresh `docker compose up`, the first cross-service calls can 503 for ~30
    seconds while registries warm — the seed script retries for this reason; your app generally
    won't notice it in normal use.
