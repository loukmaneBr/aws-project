# Aulara — Dashboard & Screen Data Map

> **Scope note (v2).** This maps the **v1 approved prototype** — the single-center **core loop** — using
> the earlier 4-actor `ADMIN`/`TEACHER`/`PARENT`/`STUDENT` model (today `ADMIN` = `OWNER`/`ORG_ADMIN`; the
> full role model is in [PERMISSIONS.md](PERMISSIONS.md)). It does **not** cover the v2 surfaces (signup,
> public directory, bulk import, the center's account/billing, scheduling depth, receivables, export/
> offboarding, platform console) — those have working APIs but no prototype screens yet; see
> [FRONTEND_GUIDE.md](FRONTEND_GUIDE.md) §7.11–7.18 and [product-context.md](product-context.md).

Every screen of the approved prototype, mapped to the API calls that power it (all through the
gateway on `:8080`, `Authorization: Bearer <JWT>`). No screen needs more than three calls.

Conventions: list endpoints return the stable envelope `{content, page, size, totalElements,
totalPages}` where noted; identity comes from the gateway headers, so "self", "own children",
"own sessions" scoping is automatic.

---

## Admin

### Dashboard (§3.1)
| Widget | Call |
|---|---|
| KPI — Active Students | `GET /api/users/stats` → `activeStudents` (+ `countsByRole`) |
| KPI — Sessions Today | `GET /api/sessions/stats` → `sessionsToday` |
| KPI — Active Subscriptions / Expiring-in-3-days | `GET /api/subscriptions/stats` → `activeCount`, `expiringSoonCount` |
| Today's Sessions list | `GET /api/sessions?scope=today` |
| **Attention Needed** feed | 3-call composition: `GET /api/subscriptions/stats` → `expiringSoon[]` (Renew) · `GET /api/change-requests?status=PENDING` (Review) · `GET /api/sessions?scope=today&status=CANCELLED` (Notify) |

### Users (§3.2)
`GET /api/users?role=&q=&page=&size=` (search + filter, envelope) · create `POST /api/users` ·
edit `PATCH /api/users/{id}` · deactivate `DELETE /api/users/{id}` · detail `GET /api/users/me`-shaped
profile via `GET /api/users/{id}` + `GET /api/users/parents/{id}/children` for the "2 children" link.

### Courses (§3.3)
`GET /api/courses` — each row carries `enrolledCount` vs `capacity` for the usage bar ·
`POST /api/courses` · `PATCH /api/courses/{id}` · roster `GET /api/courses/{id}/roster` ·
enroll `POST /api/courses/{id}/enrollments` (409 = full/duplicate) ·
withdraw `DELETE /api/courses/{id}/enrollments/{studentId}`.

### Sessions (§3.4)
`GET /api/sessions?scope=today|upcoming|past&status=&courseId=` · create `POST /api/sessions`
(teacher auto-assigned; body `courseId`, `startTime`, optional `endTime`) ·
cancel `POST /api/sessions/{id}/cancel` · reschedule `POST /api/sessions/{id}/reschedule`
(old row keeps `supersededBySessionId` → the new PLANNED row).

### Subscriptions (§3.5)
`GET /api/subscriptions?status=&page=` (usage bar = `usedSessions`/`totalSessions`, status badge,
date range) · `POST /api/subscriptions` (409 = one live plan per student) ·
renew now `POST /api/subscriptions/{id}/renew` (as ADMIN: immediate new row) ·
renewal queue `GET /api/renewal-requests?status=PENDING` + `POST /api/renewal-requests/{id}/approve|reject`.

### Payments (§3.6)
Summary strip `GET /api/payments/summary?month=YYYY-MM` → `totalCollected`, `paymentCount` ·
table `GET /api/payments?studentId=&from=&to=&page=` · record `POST /api/payments`.

### Notifications (§3.7 / §8) — same for every role
Bell badge `GET /api/notifications/unread-count` · panel `GET /api/notifications?unread=&page=` ·
click `POST /api/notifications/{id}/read` · Mark all read `POST /api/notifications/read-all` ·
composer (admin only) `POST /api/notifications/broadcast` `{all|roles|userIds, title, message}`.

---

## Teacher

### My Sessions (§4.1)
`GET /api/sessions?scope=today|upcoming|past` (automatically own-only) ·
Report a change `POST /api/sessions/{id}/change-requests` `{type: CANCEL|RESCHEDULE, proposedStartTime?, note?}`.

### Attendance (§4.2)
Roster + live counter `GET /api/sessions/{id}/attendance` → `{totalStudents, markedCount, entries[]}` ·
mark (re-markable, bulk) `PUT /api/sessions/{id}/attendance` `{marks: [{studentId, status}]}` ·
submit (partial allowed) `POST /api/sessions/{id}/attendance/submit` → session `COMPLETED`, records locked.

### Profile (§4.4)
Identity `GET /api/users/me` (name, email, `subjectArea`) ·
quick stats: `GET /api/courses?mine=true` (courses count; students = Σ `enrolledCount`) +
`GET /api/sessions/my-stats` → `sessionsThisWeek` ·
toggles `GET/PUT /api/notifications/preferences`.

---

## Parent

Child switcher: `GET /api/users/me` → `children[]` (each `studentId`, name, type). All child-scoped
calls below are guardian-checked server-side.

### Home (§5.1)
Subscription hero + renewal banner `GET /api/subscriptions/student/{childId}` (`sessionsLeft`,
usage, `endDate`, `status` drives the banner) · next session `GET /api/sessions?scope=upcoming`
(first entry; filter client-side by the child's courses from `GET /api/students/{childId}/courses`) ·
attendance summary `GET /api/attendance/students/{childId}/summary` → `attendanceRate`, counts.

### Sessions (§5.2)
Upcoming/Past `GET /api/sessions?scope=upcoming|past` · past outcome badges
`GET /api/attendance/students/{childId}` → `[{sessionId, status, markedAt}]` (join by `sessionId`).

### Subscription (§5.3)
`GET /api/subscriptions/student/{childId}` (type, usage, dates, price, status) ·
Renew plan `POST /api/subscriptions/{id}/renew` → **202** pending request ("the center will confirm
shortly"); decision arrives as a notification.

---

## Student (adult)

First-person mirror of Parent, self-scoped — same endpoints with the student's own id:
`GET /api/users/me` · `GET /api/subscriptions/student/{selfId}` · `GET /api/sessions?scope=…` ·
`GET /api/attendance/students/{selfId}` + `/summary` · `POST /api/subscriptions/{id}/renew` (202).

---

## Login (all roles)
`POST /api/users/login` → `{token, role, userId}` · `POST /api/users/logout` · `GET /api/users/me`.
There is no public registration: accounts are admin-created; the first admin is seeded from
`AULARA_BOOTSTRAP_ADMIN_EMAIL/_PASSWORD`.
