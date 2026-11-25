# Coverage: subscription-service (8084) — API → Frontend

**First generated:** 2026-10-03. **Updated after "fix all miss":** 2026-10-03. **Backend:** the zip (`aulara-main (5).zip`), live in Docker. `GET http://localhost:8084/v3/api-docs` returns 15 endpoints; 2 are internal (`/internal/export`, `/internal/purge`) and are skipped, leaving **13**. **"Who can call it" comes from the zip's controller and service source, and every row was checked live through the gateway as each demo role** (§5) — not from `docs/API_PERMISSIONS.md`, which still describes my earlier Phase L backend. **No backend change was made in this round.**

Abbreviations: **Admin** = OWNER or ORG_ADMIN. **cap** = a capability (admins hold all implicitly). **Desk** = a branch manager or front desk holding MANAGE_SUBSCRIPTIONS (both demo accounts do).

A **plan** is a student's entitlement to one course: type PACK (a number of sessions) or MONTHLY (a period), with a start and end date and a price. At most one live plan per (student, course). Creating one makes a charge in payment-service.

---

## 1. Coverage table

| Method | Path | Who can call it (zip) | `api/*.js` function | Screen(s) | Gated correctly in UI? | Status |
|---|---|---|---|---|---|---|
| GET | /api/subscriptions | **Admin only** (page, size ≤ 100, `status`) | `listSubscriptions` | Student plans → **All plans** (status filter, paging, student and course names); Fees plan card → "Their other plans" | yes (admin-only route and nav) | DONE |
| POST | /api/subscriptions | cap `MANAGE_SUBSCRIPTIONS` | `createSubscription` | Fees → student → Plan → New plan | yes (admin or `MANAGE_SUBSCRIPTIONS`) | DONE |
| POST | /api/subscriptions/{id}/renew | **Two paths on one URL.** Operator (admin or `MANAGE_SUBSCRIPTIONS`): renews at once (200). **PARENT or STUDENT**: files a renewal *request* for their own or their child's plan (202); anyone else's plan 403 | `renewSubscription` (operator), `requestRenewal` (family) | Fees → Plan → Renew; **My plans → Ask for a renewal** | operator path offered to **admin only**, narrower than the server (a desk holder cannot read the plan, so never learns an id, §4.2); family path shown to student and parent | DONE |
| GET | /api/subscriptions/{id} | Admin; the student; a guardian; desk roles refused (403) | `getSubscription` | Student plans → Requests (reads the plan a renewal would repeat, to name its course) | yes (admin screen) | DONE |
| GET | /api/subscriptions/student/{studentId} | Admin, the student, a guardian; desk refused. Returns only the **latest** plan | `getStudentSubscription` | Fees → Plan; Fees → Record payment; **My plans** (student: self, parent: each child) | yes | DONE |
| GET | /api/subscriptions/stats | cap `RUN_REPORTS` | `getSubscriptionStats` | Reports → key figures, plans ending soon | yes | DONE |
| GET | /api/subscriptions/entitlements | **Internal contract only**: every end user, even an admin, is refused | — | — | n/a | N/A (course-service's roster badge calls it) |
| POST | /api/subscriptions/plan-requests | **PARENT or STUDENT only**, for themselves or their own child; creates a PENDING first-plan request (202) | `requestPlan` | **My plans → Ask for a plan** (course chosen from the student's enrolled courses) | yes (family roles only) | DONE |
| GET | /api/renewal-requests | **Admin only** (`status` filter) | `listRenewalRequests` | Student plans → **Requests** (pending count on the tab) | yes | DONE |
| POST | /api/renewal-requests/{id}/approve | **Admin only** (not a capability). Renewal: no body. First plan: terms `{type, totalSessions?, startDate, endDate, price}` | `approveRenewalRequest` | Requests → Approve (renewal: confirm; first plan: terms form) | yes | DONE |
| POST | /api/renewal-requests/{id}/reject | **Admin only** | `rejectRenewalRequest` | Requests → Reject | yes | DONE |
| GET | /api/subscriptions/unentitled | **Admin only**: PRESENT marks no plan covered | `listUnentitled` | Student plans → **To handle** (count on the tab) | yes | DONE |
| POST | /api/subscriptions/unentitled/{id}/resolve | **Admin only** | `resolveUnentitled` | To handle → Mark handled | yes | DONE |

**Totals (13):** **12 DONE, 1 N/A.** No MISSING, MOCK, WRONG GATE or SHAPE MISMATCH on any endpoint. The student/parent **Payments** page (the money side) is still MOCK (`useCollection('invoices')`) and belongs to the payment-service pass, as do the three dashboards.

---

## 2. Request/response shape check

Compared field by field with the live OpenAPI schemas, including everything added this round.

- **Plan terms:** `createSubscription` and `approveRenewalRequest` now share one form (`PlanTerms`): `{type, totalSessions? (PACK only, min 1), startDate, endDate, price (min 0)}` = `CreateSubscriptionRequest` / `ApprovePlanRequest`. The form's end-date rule now matches the server's: the plan must end **after** it starts (before, the form accepted a same-day plan and the server then refused it).
- **`SubscriptionResponse`:** now reads `courseId` too (the plan card and the lists name the course). Still not read: `studentId` on the card (known from context), `usedSessions` (shown as `sessionsLeft / totalSessions`), `updatedAt`.
- **`RenewalRequestResponse {id, subscriptionId, studentId, courseId, requestedByUserId, status, firstPlan, createdAt}`:** all read. **A renewal carries no `courseId`** (live: `courseId: null`, `subscriptionId` set), so the queue reads the plan to say which course; a first-plan request carries the course and no `subscriptionId`.
- **`PlanRequestCreateRequest {studentId, courseId}`**, **`UnentitledAttendanceResponse {id, sessionId, courseId, studentId, reason, flaggedAt}`** (the session is read for its date; `reason` `NO_PLAN` is translated, any other value is shown as is), **`PageResponseSubscriptionResponse {content, page, size, totalElements, totalPages}`**: all read as defined.
- **Stats:** `activeCount, expiringSoonCount, expiringSoon[…]` — unchanged and matching.

Nothing the UI sends is unknown to the schema and nothing it reads is missing.

---

## 3. Per role: should vs. does (after the fixes)

| Role | Should be able to do (zip, live-checked) | UI now offers |
|---|---|---|
| **OWNER / ORG_ADMIN** | Create and renew plans; read any plan; the all-plans list and stats; answer renewal and first-plan requests; work the unentitled queue. | **All of it**: Fees plan card (new, renew, course name, the student's other plans), and a **Student plans** page (Requests, All plans, To handle) in the Finance menu. |
| **BRANCH_MANAGER / STAFF** (`MANAGE_SUBSCRIPTIONS`, `RUN_REPORTS`) | Create plans; read a student's plan and renew it (**since the §4.2 fix**); stats. Refused: the list, the requests, the unentitled queue. | Create ✓, the plan card and Renew ✓, stats ✓. No access to Student plans, matching the server. |
| **TEACHER** | Nothing here. | Nothing, correctly. |
| **PARENT** | Read their child's plan; request a renewal; request a first plan for a child. | **My plans**: one block per child with the latest plan (course, kind, status, dates, sessions left, price), "Ask for a renewal", "Ask for a plan". |
| **STUDENT** | Read their own plan; request a renewal; request a first plan for themselves. | **My plans** for themselves, same actions. |

---

## 4. Backend findings (reported only — no backend change)

1. ~~The plan queue had no consumer~~ — **now built.** The queue, the approval form and the family request screens are live and tested end to end (§5).
2. **FIXED later the same day (your approval) — a desk holder could create plans but never renew one, or record a payment.** `POST /{id}/renew` and `POST /api/payments` both need a plan id, and `GET /student/{id}` and `GET /{id}` refused branch managers and front desk. `SubscriptionService.assertViewAllowed` now also lets a **branch manager or front desk member holding `MANAGE_SUBSCRIPTIONS` or `RECORD_PAYMENT`** read a student's plan (only while capabilities are enforced; teachers and desk members with neither capability are still refused; six unit tests pin it; only the subscription-service container was recreated). Live: the desk now gets 200 on both reads (it was 403) and the Fees plan card shows the plan with **Renew** for them; everyone else is unchanged and the list, requests and unentitled queue remain admin-only. See `docs/COVERAGE_payment-service.md` §4.1.
3. **Nothing in the service is confined to a branch** (no `outOfBranchScope` check on create, renew or read), so a branch-scoped front desk could create a plan for a student of another branch. Not reproducible with the demo accounts (neither has a branch scope); this is from the source. **Still open.**
4. **`GET /student/{id}` returns only the latest plan.** Admins can now see the others (Fees plan card, All plans); a family still sees only the latest, and says so on the page. Payments also book against the latest plan only.
5. **Attendance corrections move pack counts; one of my earlier tests left student 789's pack at 9 of 10.** `AttendanceCorrectionConsumer` applies +1 / −1 (only PRESENT consumes); a refund against a pack with nothing consumed is dead-lettered. My attendance-correction test last round (PRESENT → LATE, refused and dead-lettered; LATE → PRESENT, applied) left Adam Dubois's pack at **9 of 10 sessions left instead of 10 of 10** and one message in the dead-letter queue. No API sets a pack count; a correction to LATE would refund it but change the recorded status. I have not touched it. **Needs your decision.** It is still visible in All plans ("9 / 10").
6. **Renewing retires the current plan at once, even with days left.** Live: renewing student 584's plan (3 Oct – 2 Nov) turned it `EXPIRED` immediately, and the new plan (2 Nov – 2 Dec) is `ACTIVE` before its start date. So during the rest of the period the student's "current plan" is the new one, and the old one shows as Expired in "Their other plans" although it covers today. It works (the latest plan is what attendance and payments use) but the labels are misleading.
7. **A family cannot see the state of what it asked for.** There is no "my requests" read: after "Ask for a renewal" the family only gets a confirmation and, later, a notification when the school decides. A second ask while one is pending is refused (409) and the page says "You already asked for this".
8. `GET /entitlements` is refused to every end user by design; it is course-service's contract.

---

## 5. Live verification (through the gateway, 2026-10-03)

**Backend access matrix** (unchanged and re-confirmed): `GET /api/subscriptions`, `/{id}`, `/student/{id}` (a plan exists), `/unentitled` and `/api/renewal-requests` answer 200 for the admin only, 403 for branch manager, front desk, teacher, parent and student; `/stats` 200 for admin, branch manager and front desk, 403 for the rest; `/entitlements` 403 for everyone. Writes refused as expected: create plan 403 for teacher, parent, student; plan-requests 403 for admin, branch manager, front desk, teacher (and for a parent or student asking for someone else's child); approve, reject and resolve 403 for front desk, branch manager, teacher and parent, 404 for an admin on a missing id (the guard runs first).

**UI, tested live in the browser pane:**
- *Student:* **My plans** shows their own plan, read as the student (the one path I could not test before: it works). "Ask for a renewal" → confirmation → request filed, with a notification promise; asking again shows "You already asked for this". With no enrolled course "Ask for a plan" explains there is nothing to ask for and disables Send.
- *Parent:* **My plans** shows the child with "No plan yet"; "Ask for a plan" lists the child's enrolled course and files the request.
- *Owner/admin, Student plans:* the **Requests** tab (pending count 2, then 1, then none as they were answered) showed both kinds with real names, the course, who asked and when; the renewal row also showed the plan it repeats. A **rejection** closed a request. **Approving a first plan** opened the terms form (a same-day end date and an empty price were refused), then created plan 4 for student 584 and its charge (visible in payment-service). **Approving a renewal** created the next plan (2 Nov – 2 Dec) and its charge and retired the old one (§4.6). **All plans** listed the school's plans with names, the status filter narrowed it to Active and to Expired, paging is wired. **To handle** listed the open item with the student, course, session date and reason; I generated a second item (a student with no plan marked present in a throwaway session) and **Mark handled** removed only that one.
- *Fees plan card (admin):* now names the course, and for the ZZ student lists "Their other plans" with the expired one; the New plan form refuses a same-day end with "Must end after it starts."
- French renders (page, tabs, nav entry "Forfaits des élèves").
- **Not tested live:** a parent with two children (the demo parent has one), and the 5-page walk of "other plans" for a very large school (bounded at 500 plans).

**Test data left behind (nothing can be deleted):** two plans for student 584 (the first retired, the second active from 2 Nov, 10 sessions, price 100) and their two charges, both **voided**; plan requests 1 to 6 (each either rejected or approved); a completed throwaway session 20 with Lucas marked present, his unentitled item resolved; student 653 was enrolled in the course and withdrawn again. **Student 789's pack is still 9 of 10** (§4.5).

---

## 6. What is left

1. **Backend decisions for you:** §4.3 (no branch confinement), §4.5 (repair 789's pack count), §4.6 (a renewal marks the current plan Expired immediately). (§4.2, the desk reading plans, is fixed.)
2. **Mock, not subscription-service:** the student/parent Payments page, the three dashboards and the parent header's child switcher belong to the payment-service pass and later.
3. `docs/API_PERMISSIONS.md` and `docs/COVERAGE_user-service.md` still describe the Phase L backend.

Say "next service" and I'll do payment-service the same way.
