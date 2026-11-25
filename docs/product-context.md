# Aulara — Product Context Document

**Purpose.** A product-level briefing for a Product Designer (human or Claude Design) so they can make
strong UX/UI decisions without reading the engineering history. It documents the *product reality* —
users, jobs, workflows, rules, states, constraints, and opportunities. It does **not** design the UI.

**How to read the confidence tags.**
- Unmarked statements are **facts** grounded in the codebase, backend docs, or explicit project decisions.
- **[Inferred]** — a reasonable deduction from the code/business logic, not stated outright.
- **[Unknown]** — genuinely undecided, or not determinable from available evidence.

**Current reality in one paragraph.** Aulara is **backend-complete but frontend-not-yet-built**. The
server side (a Spring Boot microservices platform behind one API gateway) is implemented and tested. An
**approved UI prototype existed at an earlier phase** (documented in `docs/FRONTEND_GUIDE.md` and
`docs/DASHBOARDS.md`), but **no frontend code exists in this repository**, and that prototype predates
several major backend additions (multi-tenancy, the 7-role model, the SaaS commercial layer, the public
school directory, org self-signup, and bulk import). The intended client is a **Flutter app**. So the
designer is not starting from zero — there is a strong prototype for the operational "core loop" — but
must extend and reconcile it with a substantially larger backend.

---

## 1. Product Overview

**What is the product?**
Aulara is a **management platform for tutoring / language-learning centers** — the software a small
education business uses to run its daily operations: enrolling students, scheduling classes, taking
attendance, managing each student's prepaid session plan, recording payments, and keeping families
informed. It is a **multi-tenant SaaS**: many independent centers ("organizations") each run their own
isolated world inside one platform, and the platform itself is a business those centers subscribe to.

**What problem does it solve?**
Small tutoring/language centers typically run on paper, spreadsheets, and messaging apps. Aulara ties the
operational loop together: when a teacher marks attendance, the student's prepaid plan automatically
decrements, the family is notified, and the front desk can see who is running low and needs to renew —
without anyone re-keying data across tools.

**Who needs it?**
The **owner and administrators** of a tutoring/language center, its **teachers**, and the **families**
(parents/guardians) and **adult students** it serves. [Inferred] The market is small-to-mid independent
centers, plausibly French-speaking / North African first — notification and email templates are
**French**, and seed/test data uses the `Africa/Casablanca` timezone and French-Arabic names.

**Why would users use it?**
- Admins: one place to run the center; less manual reconciliation; a clear view of who needs attention today.
- Teachers: a fast attendance flow and a clear view of their own sessions.
- Families: transparency into their child's schedule, attendance, and remaining sessions, plus timely notices.

**Core value proposition.**
The **automatic operational loop** — *enrollment → scheduling → attendance → plan deduction/expiry →
family notification* — with money and communication wired in. The center stops manually tracking "how
many sessions does this student have left" and "who do I need to remind to renew/pay."

**Primary use case.**
A center's front desk and teachers run the daily loop; the owner/admin oversees people, courses, money,
and renewals. **[Fact] Payments are a manual office ledger** (cash / card-at-desk / bank transfer recorded
by staff) — **there is no online payment flow** to design.

**What makes it different?** [Inferred / partly Unknown]
Differentiation is not explicitly stated. Observable emphases: a tight, session-plan-centric loop for
*tutoring* (not full K-12 school management); manual/cash-friendly money suited to small centers; strong
multi-tenant isolation; and offline-tolerant daily operations (attendance can be captured and reconciled
even after a device was briefly offline). Whether these are *marketed* differentiators is **[Unknown]**.

---

## 2. Target Users

Aulara has **two distinct audiences**: the **tenant** users (people inside a center) and the **platform
operator** (the SaaS business running Aulara). The prototype only ever addressed tenant users.

### 2.1 Center Owner (`OWNER`)
- **Who:** owns/runs the center; the account created when a center signs up.
- **Goals:** run a healthy business — staff it, keep classes full, keep money flowing, and manage the center's own subscription to Aulara. The *only* role for billing/plan, appointing admins, and deleting/offboarding the org.
- **Actions:** everything an admin does, plus manage admins, view the center's SaaS bill/plan, request offboarding, export the center's data.
- **Info needed:** center-wide KPIs, money, who needs attention, plan/usage limits, billing standing.
- **Friction risks:** owner-only powers are mixed into an admin-shaped surface; **two different "money" concepts** exist — what the *center* pays Aulara (billing) vs. what the *center collects from families* (payments/receivables). The UI must never conflate them.

### 2.2 Administrator (`ORG_ADMIN`)
- **Who:** staff the owner appoints to administer the center.
- **Goals:** the operational running of the center — people, courses, enrollment, scheduling, attendance oversight, subscriptions, payments, review queues, broadcasts.
- **Actions:** full CRUD across operational domains (everything except owner-only powers).
- **Info needed:** the admin dashboard (KPIs, today's sessions, an "attention needed" feed), searchable directories, review queues.
- **Friction risks:** the admin surface is broad; without strong hierarchy it becomes a wall of tables.

### 2.3 Branch Manager / Front-desk Staff (`BRANCH_MANAGER`, `STAFF`)
- **Who:** the person(s) running one location / the reception desk.
- **Goals:** operate the front desk — see the schedule and attendance, help families renew, take payments. [Inferred]
- **Important caveat [Fact]:** these roles **exist** and can be **branch-scoped**, but in the *current backend* their write powers are largely **not yet implemented** — admin write actions gate on `OWNER`/`ORG_ADMIN` only. Today they have **operational read visibility** (schedule/attendance) but cannot perform most admin writes. Treat "what STAFF can do" as **evolving / partly [Unknown]**, not full front-desk capability.

### 2.4 Teacher (`TEACHER`)
- **Who:** instructors.
- **Goals:** teach and record — see *their own* sessions, take attendance quickly, flag when a session must change.
- **Actions:** view own sessions; mark/submit attendance; raise a **change request** (cancel/reschedule) for admin approval; manage own notification preferences.
- **Info needed:** today's/upcoming sessions, the class roster, a live "marked X of Y" counter.
- **Friction risks:** attendance is the highest-frequency task — it must be fast and forgiving. Teachers cannot self-approve schedule changes; they *request*.

### 2.5 Parent / Guardian (`PARENT`)
- **Who:** the legal guardian of one or more students. A parent can have several children; a child can have several guardians.
- **Goals:** stay informed and act on their children — view sessions, attendance, remaining plan; request a renewal; receive notices.
- **Actions:** **read-only** over each child's data; **request** a renewal (cannot renew directly); read/act on notifications; manage preferences.
- **Info needed:** per-child schedule, attendance history, plan status (sessions left / expiry), renewal prompts.
- **Friction risks:** multi-child households need a clear, persistent child switcher; parents *request* renewals but don't control money, so "what happens next" must be set clearly.

### 2.6 Adult Student (`STUDENT`)
- **Who:** a learner old enough to have their own login. **[Fact] Minor students have no login** — they exist only as records managed through their guardians.
- **Goals / actions / info:** the same as a parent, but **self-scoped**.

### 2.7 Platform Operator (`PLATFORM_ADMIN`) — effectively a different product
- **Who:** the people who run Aulara-the-business, **outside** any tenant.
- **Goals:** provision/administer centers across all tenants — the commercial control plane (create orgs, manage plans/price bands, issue invoices, watch the signup funnel, suspend/restore/offboard tenants).
- **[Fact]** Architecturally separate (cross-tenant, no org context); had **no prototype UI**. Whether it gets a UI, and whether it lives in the same app, is **[Unknown]**.

### 2.8 Prospective center / visitor (unauthenticated) — new, no prototype
- **Who:** someone browsing publicly, or an owner about to sign their center up.
- **Goals:** browse the **public school directory**, view a school's public profile, and **request a subscription** (start signup). [Fact: APIs exist; no UI designed.]

---

## 3. User Roles & Permissions

Source of truth: `docs/PERMISSIONS.md` (role model v2) and the enforced code gates
(`requireAdmin()` = OWNER/ORG_ADMIN; `requireOwner()` = OWNER). **Invariant:** an organization always has
**≥1 active OWNER** — the last one cannot be deactivated.

| Role | Can do | Cannot do | Key restrictions | Data they can access |
|---|---|---|---|---|
| **OWNER** | Everything an admin can, **plus**: create/manage OWNER & ORG_ADMIN accounts; org status/plan/**billing**; org deletion/offboarding; data export; renew immediately | — | The only role for owner-only powers; cannot be the last one deactivated | All of the org's data (own tenant only) |
| **ORG_ADMIN** | Manage users (create staff/teacher/parent/student), deactivate/reactivate, search & stats; courses/enrollment; sessions/attendance oversight & change-request decisions; subscriptions & payments admin; broadcasts; renew immediately | Create/manage OWNER/ORG_ADMIN; billing/plan; delete org | Admin-level; not owner-level | All of the org's operational data (own tenant only) |
| **BRANCH_MANAGER** | **[Current]** operational read of schedule & attendance (optionally branch-scoped) | Most admin writes (not implemented for this role today) | Branch scoping via `user_branches` (no rows = org-wide). Write scope is **evolving** | Schedule/attendance read; branch-scoped where assigned |
| **STAFF** (front desk) | **[Current]** operational read of schedule & attendance | Most admin writes today; a "STAFF finance-visibility" flag is a future item | Branch scoping as above | Schedule/attendance read |
| **TEACHER** | View **own** sessions; mark/submit attendance for own sessions; raise change requests; manage own notification preferences | Admin CRUD; approve own change requests; see other teachers' sessions | Own courses/sessions only; branch-scoped where assigned | Own sessions, their rosters, own profile/stats |
| **PARENT** | View **own children's** sessions/attendance/plan; **request** renewal; read/act on notifications; manage preferences | Any write to child records; renew directly; see other families | Own children only | Own children's read data |
| **STUDENT** (adult) | Same as parent, **self-scoped** | Same restrictions, for self | Self only | Own read data |
| **PLATFORM_ADMIN** | Cross-tenant control plane: provision orgs, manage plans/bands, invoices, funnel, suspend/restore/offboard | Operate *inside* a tenant's app as a tenant user | **Outside** the tenant RBAC model; no org context | Cross-tenant registry & commercial data (not tenant operational content by default) [Inferred] |

Note: `PARENT`/`STUDENT` may **request** a renewal; only `OWNER`/`ORG_ADMIN` renew immediately.

---

## 4. Core User Workflows

Focus is on user goals, not backend mechanics. "System does" is included only where it affects what the
user should see next.

### W1 — Take attendance (Teacher) — the highest-frequency workflow
1. **Start:** teacher opens today's sessions (auto-scoped to them) and picks a session that has started.
2. **Do:** sees the roster with a live "marked X of Y" counter; marks each student present/absent (re-markable, can bulk-mark); then submits.
3. **Decision:** submit even if not everyone is marked? (Partial submit is allowed but should be confirmed.)
4. **System:** on submit, the session becomes **completed** and records **lock**; each present student's plan **decrements by one session**; families are **notified**.
5. **Outcome:** attendance recorded, plans updated, families informed — automatically.
6. **Alternative paths:** correct a mistake *after* submitting → an **attendance correction** (admin-gated, time-boxed, audited) rather than a free edit; a session that shouldn't run → teacher raises a **change request** instead of marking.
7. **Errors/edge:** device was offline during the class → attendance can still be captured and reconciled later, but a very old offline replay may be rejected as expired [Inferred: `op_expired`]; submitting a session that isn't in a markable state fails.

### W2 — Enroll a student & set up their plan (Admin)
1. **Start:** admin creates or finds the student (minor → attach guardian(s); adult → has own login).
2. **Do:** enroll the student in a course; create a **subscription** (a prepaid plan: a pack of sessions or a monthly plan).
3. **Decisions:** which course, which plan type, capacity available?
4. **System:** enrollment counts against the center's **plan allowance** (see W7); a student may have only **one live plan at a time**.
5. **Outcome:** the student is enrolled with an active plan that attendance will draw down.
6. **Alternatives:** bulk-onboard staff/teachers via **spreadsheet import** (see W6).
7. **Errors:** course **full or duplicate** enrollment → 409; a **second live plan** for the same student → 409; enrolling beyond the center's plan limit → **upgrade required** (W7).

### W3 — Renew a plan (Parent requests → Admin acts, or Admin direct)
1. **Start:** a plan is **expiring soon** or **expired** (family sees a banner; admin sees it in the attention feed / renewal queue).
2. **Do:** parent/adult student taps **Request renewal**; admin reviews the **renewal queue** and approves/rejects, or renews immediately.
3. **Decision:** approve now, reject, or wait.
4. **System:** approval creates the new plan period; the family is notified.
5. **Outcome:** continuity of the student's sessions.
6. **Alternatives:** admin renews directly without a request.
7. **Errors:** duplicate live plan; request on a plan that no longer needs it.

### W4 — Schedule & run sessions (Admin sets up, Teacher runs)
1. **Start:** admin schedules sessions — individually, or by generating them from a **recurring weekly template**.
2. **Do:** assign course, time, teacher, room; the system checks for **teacher/room double-booking** and **holidays**.
3. **Decisions:** reschedule, cancel, or (if a teacher is out) arrange a **substitution / make-up**.
4. **System:** conflicts return an **actionable 409**; a reschedule preserves a link from the old session to the new one; cancellations/substitutions notify affected families.
5. **Outcome:** a conflict-free timetable that teachers then run (W1).
6. **Alternatives:** on-demand vs. scheduled generation; a teacher-initiated change request that an admin approves.
7. **Errors:** double-booking, scheduling on a holiday, editing a session already completed.

### W5 — Record money (Admin) — manual ledger
1. **Start:** a family pays at the desk (cash/card-at-desk/transfer), or a **charge** is issued (registration/tuition/pack).
2. **Do:** admin records the payment; the system **allocates** it against outstanding charges and issues an **immutable receipt**.
3. **Decisions:** which charges to settle; discounts/installments on a charge; **void** a charge (never edit).
4. **System:** balances are **derived** (charges − allocations); receipts are **gap-averse and immutable**; **debtors** and a **finance summary** update.
5. **Outcome:** an accurate, auditable money picture; families can see their balance.
6. **Alternatives:** issue a charge now, collect later.
7. **Errors:** over-allocation; voiding a settled charge is handled by credit, not edit.

### W6 — Bulk import staff from a spreadsheet (Admin) — newest workflow
1. **Start:** admin uploads an `.xlsx`/`.csv` of personnel (roles TEACHER/STAFF/BRANCH_MANAGER).
2. **Do:** reviews a **preview** showing valid rows, invalid rows (with reasons), and duplicates; then **explicitly confirms**.
3. **Decision:** fix the file and re-upload, or confirm to commit.
4. **System:** on confirm, all valid rows are created in **one transaction** (all-or-nothing); an **import history** records who imported what and the outcome.
5. **Outcome:** many people onboarded in one action; imported staff set their own password via **Forgot password** (no passwords in files).
6. **Alternatives:** — (students / other record types not yet supported).
7. **Errors:** missing required column → whole file rejected; malformed/oversized/garbage file → clean error; a mid-commit failure → the **entire import rolls back**, nothing partial is created.

### W7 — Grow past the plan limit (Admin) — commercial gate
1. **Start:** admin tries to enroll/activate a student beyond the center's **active-student allowance**.
2. **Do:** sees an **"upgrade required"** signal; the owner reviews usage vs. the plan.
3. **System:** enrollment is **blocked** at the limit; usage is metered and reconciled.
4. **Outcome:** the center is prompted to move to a larger plan/price band.
5. **Errors/edge:** usage drift is self-healing; the gate is a hard stop, not a warning.

### W8 — A center signs up (Owner) — funnel, new
1. **Start:** a prospective owner starts **signup** (choose a name/slug, provide owner details).
2. **Do:** verify email → the org goes live (trial); log in.
3. **System:** an unverified org is inert and purged if never activated; signup is throttled and enumeration-safe.
4. **Outcome:** a live center on a trial.
5. **[Fact]** There is **no open self-registration for individual end-users** — only this org-level funnel; a center's users are provisioned by its admins.

### W9 — Browse the public directory (Visitor) — new
1. **Start:** a visitor opens the public school directory (no login).
2. **Do:** searches/filters schools, opens a school's **public profile** (name, city, description).
3. **System:** only schools that **opted in** appear; a private/unknown school is a plain "not found".
4. **Outcome:** discovery; a path toward signup/subscription request.

### W10 — Offboard / export a center's data (Owner + Platform) [Inferred UX; APIs exist]
1. **Start:** owner requests offboarding or a **full data export**.
2. **System:** export assembles a complete cross-service bundle of the org's data; offboarding is **dual-control** (owner requests, platform confirms) and then purges with **zero residue**.
3. **Outcome:** data portability and clean deletion (data-protection / GDPR-style).

---

## 5. Product Entities & Concepts

Only concepts that exist in the system. Described from the user's perspective.

- **Organization (a "center" / "school", the tenant).** The center itself. Properties: name, URL-safe **slug**, timezone, **lifecycle status**, and opt-in public-directory fields (public listed, city, description). Relationships: has branches, users, courses, sessions, subscriptions, money, a SaaS subscription. Users do: sign up, configure, opt into the public directory, export, offboard. States: see §7.
- **Branch (location).** A physical site of a center (name, address, active). A center has ≥1. Staff/teachers can be scoped to branches. Rooms belong to branches.
- **User (person).** Anyone with a record. Properties: name, email (login for non-minors), phone, **role**, status. Relationships: parent↔student links; teacher↔courses/sessions; branch assignments. States: ACTIVE / INACTIVE.
- **Student.** A learner. Type **MINOR** (no login; managed via guardians) or **ADULT** (own login). Has profile (DOB), guardians (if minor), enrollments, one live subscription. Users do: enroll, view, renew.
- **Guardian (parent).** A user linked to ≥1 student; the recipient of a minor's notices and the requester of renewals.
- **Teacher.** A user with a subject area, own courses/sessions, and an attendance responsibility.
- **Course.** A class offering: name, level, **capacity**, teacher. Has a **roster** (enrollments). Users do: create, enroll/withdraw, view usage (enrolled vs. capacity).
- **Enrollment.** The link of a student to a course. Counts against the center's plan allowance.
- **Session (class instance).** A scheduled occurrence: course, time, teacher, room. Has attendance. States: planned / cancelled / completed / rescheduled(superseded) / substituted. Users do: schedule, reschedule, cancel, substitute, run attendance.
- **Schedule template.** A recurring weekly pattern that **generates** sessions (skipping holidays, flagging conflicts).
- **Room / Holiday.** Branch-scoped rooms and an org holiday calendar used for conflict checks.
- **Attendance.** Per-session presence records; a live "marked X of Y"; **submit locks** them; corrections are separate and audited.
- **Change request.** A teacher-raised proposal to cancel/reschedule/substitute a session, decided by an admin. States: pending / approved / rejected.
- **Subscription (student plan).** A student's prepaid plan: a **pack** (session count) or **monthly**. Properties: sessions used/total, date range, status. Rule: **one live plan per student**. Attendance decrements it. States: active / expiring-soon / expired.
- **Renewal request.** A parent/student ask to renew, decided by an admin. States: pending / approved / rejected.
- **Charge / Payment / Receipt (money the center collects).** A **charge** is an amount owed (with optional discount/installments; can be voided). A **payment** is money received (cash/card/transfer), **allocated** to charges. A **receipt** is an immutable, gap-averse record of a payment. Balances are **derived**.
- **Finance summary / Debtors.** Aggregates for the admin: collected vs. outstanding, who owes.
- **Notification.** An in-app message (the "bell") for domain events, plus **preferences** and admin **broadcasts**. Also email.
- **SaaS Plan / Price Band / SaaS Subscription / Invoice (money the center pays Aulara).** The commercial layer: plans, size-based price bands, the center's own subscription (trial → active → past-due → suspended), and **manual invoices** (settled out-of-band). **Distinct from the family-facing money above.**
- **Org usage / Entitlement.** The center's active-student count vs. the plan's allowance; the **upgrade-required** gate.
- **Import job.** A bulk-import attempt: type, filename, counts, status, who/when. States: previewed / committed / failed / expired.
- **Audit log.** A who-did-what-when trail for sensitive actions.

---

## 6. Business Rules (UX-affecting)

- **An org always has ≥1 active OWNER.** The last owner cannot be deactivated — the UI must prevent or clearly block it.
- **Owner-only powers:** billing/plan, creating/managing OWNER & ORG_ADMIN accounts, org deletion/offboarding, data export. Admins cannot do these.
- **Minors have no login and no credentials.** They are created *with* ≥1 guardian; the UI must collect a guardian for a minor and must never offer a minor a password/email login.
- **One live subscription per student.** Creating a second is a conflict (409) — the UI should surface this inline, not as a dead error.
- **Attendance submit locks the records.** After submit, changes go through a **correction** flow that is admin-gated, time-boxed (a bounded window in the org's timezone), and audited — not a free edit.
- **Charges are voided, never edited; settled charges are reversed by credit.** Receipts are immutable and numbered gap-averse. Money UIs must be append-only in feel.
- **Teachers request; admins decide.** Teachers cannot approve their own schedule changes; parents/students request renewals but cannot renew.
- **The growth gate is a hard stop.** Enrollment beyond the plan allowance is *blocked* (upgrade required), not merely warned. The UI must explain the block and the path to resolve it.
- **Bulk import is preview-then-explicit-confirm; commit is all-or-nothing.** Never auto-commit an upload; a failed commit creates nothing.
- **Public directory is opt-in and private by default.** Only opted-in, active/trial orgs appear; a private/unknown profile is an indistinguishable "not found".
- **Signup is org-level only; no open end-user self-registration.** End users are provisioned by admins (or imported).
- **Tenant isolation is absolute.** A user only ever sees their own org's data (and, within it, only what their role scopes to — teachers see own sessions, parents see own children, etc.). Cross-tenant access returns "not found," never "forbidden," to avoid leaking existence.
- **Conflicts are actionable.** Double-booking a teacher/room, or scheduling on a holiday, must be surfaced with enough context to resolve, not a generic error.
- **Session-plan coupling.** Marking a student present *spends* a session; corrections adjust the balance. Users should understand attendance ↔ plan cause-and-effect.
- **Renewals/expiry drive proactive prompts.** "Expiring soon" (a few days out) and "expired" are first-class signals the product is built to surface.

---

## 7. Product States

**Generic UI states to design for:** empty, loading, success, error, permission-denied (rendered as
"not found" for cross-tenant), rate-limited/too-many-attempts (login and some writes are throttled).

**Product-specific entity states (facts from the backend):**
- **Organization lifecycle:** `PENDING_VERIFICATION` → `TRIAL` → `ACTIVE` → `PAST_DUE` → `SUSPENDED` → `ARCHIVED`. Suspended blocks tenant logins; archived is terminal (offboarding).
- **SaaS subscription (center → Aulara):** trialing → active → past-due → suspended (mirrors org status). **Invoice:** draft → issued → paid → void.
- **User:** ACTIVE / INACTIVE (soft delete; deactivation is an immediate lockout).
- **Student type:** MINOR (no login) / ADULT.
- **Session:** planned / cancelled / completed / rescheduled (superseded by a new session) / substituted / (generated).
- **Attendance entry:** unmarked / present / absent; per-session: not-submitted → **submitted (locked)**; plus a separate **corrected** state.
- **Change request:** pending / approved / rejected.
- **Subscription (student plan):** active / expiring-soon / expired.
- **Renewal request:** pending / approved / rejected.
- **Charge:** outstanding / partially-allocated / settled / void; installment sub-states [Inferred].
- **Notification:** unread / read; send-status for email (queued / sent / failed / skipped) [Inferred visibility].
- **Import job:** previewed → committed / failed / expired.
- **Entitlement:** within-allowance / **upgrade-required (blocked)**.

---

## 8. Existing Product Architecture (from the user's perspective)

> **Do not treat the backend service map as the UI navigation.** The backend is split into ~10
> microservices for engineering reasons. Users think in *jobs*, not services.

**The user's mental model has a few coherent areas:**
- **People** — students (+ their families), teachers, staff. (Backend: user-service.)
- **Learning** — courses & enrollment. (course-service.)
- **Schedule & attendance** — the timetable, running classes, marking attendance, change requests, rooms/holidays, substitutions. (session-service.)
- **Plans** — each student's prepaid subscription and renewals. (subscription-service.)
- **Money (family-facing)** — charges, payments, receipts, balances, finance. (payment-service.)
- **Communication** — the notification bell, preferences, broadcasts, email. (notification-service.)
- **The center itself** — its profile, branches, public listing, and *its own* SaaS billing/plan/usage. (organization-service.)
- **Cross-tenant operations** — the platform console (a separate operator surface). (organization-service, platform routes.)

**The approved prototype's screen structure** (per `FRONTEND_GUIDE.md` / `DASHBOARDS.md`, earlier phase):
- **Admin:** Dashboard (KPIs + Today's sessions + an **"Attention Needed"** feed) · Users · Courses · Sessions · Subscriptions · Payments · Notifications (bell + broadcast composer).
- **Teacher:** My Sessions · Attendance · Profile.
- **Parent:** Child switcher · Home · Sessions · Subscription.
- **Adult Student:** as Parent, without the switcher.
- **All:** a login that routes by role; a shared notification bell.

This structure covers the **core operational loop only**. It has **no** screens for: the platform/commercial
console, public directory, org signup, SaaS billing/plans/usage/upgrade, bulk import, offboarding/export,
scheduling *generation/templates/rooms/holidays/substitutions*, or the detailed *receivables* money model.
Those are backend-present but **UI-undesigned**.

---

## 9. Existing UX/UI Decisions

### Explicit decisions (documented, but from the earlier prototype phase)
- **A 4-actor UI model** — `ADMIN`, `TEACHER`, `PARENT`, `STUDENT` — with the login **routing by role**. *(Contradiction: see below; the backend now has 7 tenant roles + platform.)*
- **No open sign-up screen** in the prototype era; **401 shows a generic "invalid credentials."**
- **Admin Dashboard** = KPI cards (active students, sessions today, active/expiring subscriptions) + a **Today's Sessions** list + an **"Attention Needed"** feed (expiring plans → Renew, pending change requests → Review, cancelled sessions → Notify).
- **Attendance** as a fast **tap-to-mark** flow with a live "marked X of Y" counter and a submit (partial submit confirmed).
- **A shared notification "bell"** pattern (unread count, panel, mark-read, mark-all-read) for every role; **broadcast composer** is admin-only.
- **Parent multi-child** handled by a **persistent child switcher**.
- **Renewal is a request** for parents/students and **immediate** for admins.
- **Payments recorded via a "record" action/drawer**; a monthly summary strip.
- **A performance/simplicity rule:** "no screen needs more than three API calls." [Fact, from DASHBOARDS.md]
- **Manual money only** — no online payment UI to build.

### Inferred decisions
- **The client is a Flutter app** [Fact from the conversation] — **[Inferred]** likely mobile-first (teacher attendance and parent views suit phones), with web as at least a development target (CORS allows `localhost:3000` and `:5173`).
- **French / North-African locale first** [Inferred] — FR email/notification templates; `Africa/Casablanca` data.
- The public directory + signup + import were built **"for the Flutter frontend"** [Fact] but their screens are **not yet designed**.

### Unknown (deliberately open — the designer has freedom)
- All **visual design**: color, typography, layout, navigation pattern (sidebar vs. tab bar vs. …), density.
- Whether the app is **one app for all roles** or **separate apps/experiences** (e.g., a teacher/parent app vs. an admin console vs. a platform console).
- Whether **BRANCH_MANAGER/STAFF** get distinct experiences or fold into the admin surface.
- Onboarding/first-run for the **signup funnel** and empty new centers.
- Whether the **platform-admin console** and **public directory** are the same app, a separate web app, or out of scope for the first design.
- Localization/RTL scope (French is present; Arabic is [Unknown]).

---

## 10. Design Constraints

- **Permission/role constraints:** the role → capability matrix (§3) is enforced server-side. The UI must not offer actions a role cannot perform. Cross-tenant reads return "not found," not "forbidden."
- **Two separate money models:** family-facing (charges/payments/receipts) vs. center-facing (SaaS billing/invoices). Must be visually and conceptually distinct.
- **Immutability & audited flows:** submitted attendance, receipts, charges (void-not-edit), imports (confirm-then-commit). The UI must reflect "you can't just edit this" and route to the correct corrective flow.
- **Hard business gates:** the growth/entitlement gate blocks enrollment; one-live-plan-per-student; conflict blocks on scheduling. These are *stops*, not warnings.
- **Manual, cash-friendly money:** no payment processor; the office types in what was collected. No card forms, no checkout.
- **Multipart upload + preview/confirm** for import: a two-step flow with a potentially large review table (up to ~2000 rows, capped).
- **Offline tolerance for attendance** [Inferred]: the daily loop is built to survive brief connectivity loss and reconcile; the UI should not assume perfect connectivity for attendance capture.
- **No frontend exists yet:** the design is greenfield on the client, but must fit the existing API contracts (documented in `FRONTEND_GUIDE.md` / `DASHBOARDS.md` / per-domain docs) — request/response shapes, list pagination envelopes, and error semantics are fixed.
- **Localization:** French content exists; the design should assume localizable strings. RTL/Arabic scope [Unknown].
- **Security posture:** JWT with short access tokens + refresh; login and some writes are rate-limited; the app must handle 401/refresh and 429 gracefully.
- **Regulatory [Inferred]:** the presence of data export + dual-control offboarding + zero-residue purge + PII masking implies a **data-protection / GDPR-style** obligation. Designs touching personal data (students, guardians, staff) should support export/erase visibility and avoid unnecessary PII exposure.

---

## 11. Important Edge Cases

- **Multi-guardian / multi-child households.** A child can have several guardians; a guardian several children. What happens: notices go to all guardians; either guardian can request a renewal. The user needs a clear child switcher and clarity on "who else can see/act." The design must not assume one-parent-one-child.
- **Minor with no login.** A student may exist with **no email/password**. What happens: they never authenticate; everything is via guardians. The design must never show login/credential fields for minors, and family screens must represent "acting on behalf of a child."
- **Plan runs out mid-cycle / expiring soon.** A student's sessions hit zero or the plan is days from expiry. What happens: attendance can't draw down a depleted plan [Inferred]; families and admins get proactive prompts. Users need an unmistakable "renew now" path and to understand consequences of not renewing.
- **Attendance correction after lock.** A teacher marked someone wrong and already submitted. What happens: not a free edit — an admin-gated, time-boxed, audited correction that also fixes the plan deduction. Users need to know the record is locked and how to request a fix.
- **Scheduling conflict / holiday.** A new session double-books a teacher/room or lands on a holiday. What happens: an actionable 409. The user needs to see *what* conflicts and *when*, and choose another slot/room/teacher.
- **Growth gate hit.** Enrolling one more student is blocked by the plan allowance. What happens: hard stop with "upgrade required." The user (admin) needs to understand it's a plan limit and route the owner to upgrade.
- **Import with mixed results.** An upload has valid + invalid + duplicate rows. What happens: a preview with per-row reasons; only valid rows commit; any mid-commit failure rolls back everything. The user needs to review, fix, and re-upload confidently.
- **Duplicate live plan / duplicate enrollment / full course.** 409s that are *expected product states*, not errors. The user needs inline, human explanations ("this student already has an active plan").
- **Suspended / past-due center.** The center itself is behind on its Aulara bill. What happens: logins may be blocked (suspended); features may gate. Users need clear messaging distinct from operational errors.
- **Rate-limited login / too many attempts.** What happens: a temporary lockout (per account). The user needs a "try again later" that doesn't reveal whether the account exists.
- **Offboarding in progress.** A center requested to leave. What happens: dual-control; data may be exported then purged. Users need to understand the irreversibility and the export option.

---

## 12. Integrations & External Systems

- **Email provider (transactional email).** Sends verification, password-reset, and family notifications; French templates; retries then dead-letters on outage. **UX impact:** email is the channel for signup verification and password recovery; the app must handle "check your email" flows and the possibility that email is delayed. [Inferred provider details are not user-visible.]
- **In-app notifications ("the bell").** First-class in-app channel for domain events + admin broadcasts, with per-user preferences and a "floor" of always-on critical notices. **UX impact:** the bell is a core, cross-role surface.
- **The API gateway (single entry point).** All client calls go through one gateway that handles auth, identity, rate limits, and CORS. **UX impact:** the app authenticates once and gets role/tenant context; must handle token refresh and 429.
- **No payment processor / no third-party billing.** Money is manual. **UX impact:** no external checkout, no card entry.
- **[Unknown]** Any SMS/WhatsApp, calendar export, or analytics integrations — none evidenced.

---

## 13. Design Opportunities (opportunities, not decisions)

- **Lead with "what needs attention today," not raw tables.** The backend already computes an attention feed (expiring plans, pending change requests, cancelled sessions). The single biggest UX lever is turning the admin's day into a prioritized action list rather than seven navigable data grids.
- **Make attendance frictionless.** It's the most frequent action and mobile-first. Opportunity: one-tap marking, a strong "X of Y" progress signal, forgiving submit, and a graceful offline story.
- **Surface the session-plan cause-and-effect.** Users may not intuit that marking present spends a session. Opportunity: make "sessions remaining" and its depletion visible at the moments it matters (attendance, family home, renewal prompt).
- **Separate the two "moneys" unmistakably.** Family payments vs. the center's own Aulara bill are different mental models; a designer should give them different homes and language.
- **Progressive disclosure for the complex money model.** Charges/allocations/receipts/installments/void are powerful but heavy. Opportunity: a simple "record a payment / see who owes" front, with the ledger depth revealed on demand.
- **Reframe the growth gate as a helpful upgrade moment.** A hard block can feel punitive; opportunity to make "you're at your plan limit — here's how to grow" a positive, owner-directed flow.
- **Unify the scheduling depth (templates, generation, conflicts, rooms, holidays, substitutions) behind a calendar-first mental model** rather than exposing each backend capability as a separate screen.
- **Design the new public/commercial surfaces coherently** (public directory, signup, subscription request, role-based login/register) — these are net-new and currently only exist as APIs; there's freedom to make onboarding excellent.
- **Reconcile the role model.** The 7 backend roles vs. the prototype's 4 UI actors is an opportunity to design a clean role experience (e.g., group front-desk roles, or clarify OWNER vs. ORG_ADMIN) rather than expose raw enums.
- **Empty and first-run states matter** for a brand-new center (no students, no sessions, no money yet) — a strong onboarding could be a differentiator.
- **Notifications as a driver, not just a log.** The bell can be the connective tissue that pulls each role into the right action (renew, review, notify).

**Where the product model may create friction:** the under-implemented BRANCH_MANAGER/STAFF roles (design may over-promise capability they don't yet have); the two-money split; the immutability/correction flows (users expect to "just edit"); and the gap between the small prototype and the much larger backend (many capabilities have no designed home).

---

## 14. Questions & Unknowns

### Critical (block or strongly shape the design)
- **Which experiences are we designing first, and for whom?** One app for all tenant roles? A separate admin console? Is the platform-admin console and/or public directory in scope now? [Unknown]
- **What is the real capability of BRANCH_MANAGER/STAFF** we should design toward — current (read-mostly) or intended (full front desk)? [Unknown / evolving]
- **Target platform & form factor:** mobile-only, web, or both? Which roles on which? [Inferred Flutter; specifics Unknown]
- **How should the 7 backend roles map to UI experiences?** Keep OWNER/ORG_ADMIN distinct in the UI, or present a unified "admin"? [Unknown]

### Important
- **Localization scope:** French only, or French + Arabic (RTL)? [Unknown]
- **Onboarding/first-run** expectations for a new center and for the signup funnel. [Unknown]
- **Whether the public directory + signup + subscription-request** form a marketing/web experience separate from the operational app. [Unknown]
- **Notification preference granularity** users actually want. [Unknown]
- **Reporting/analytics** expectations beyond the existing KPI/finance summaries. [Unknown]

### Nice to know
- Branding, tone, and any existing visual identity. [Unknown]
- Competitive positioning / explicit differentiators. [Unknown]
- Volume expectations (students per center, sessions per day) that would drive density/performance choices. [Inferred small-to-mid]
- Accessibility targets. [Unknown]

---

## Product Design Brief

**What are we designing?**
The client experience for **Aulara**, a multi-tenant SaaS platform that lets small **tutoring /
language-learning centers** run their operations. The backend is built and stable; the frontend
(intended **Flutter**) does not exist yet. An approved prototype covers the operational "core loop" for a
single center but predates a much larger backend (multi-tenancy, a 7-role model, a SaaS commercial layer,
a public directory, org self-signup, and bulk import) — so there is real design work to extend and unify.

**Who is it for?**
Inside a center: **Owner, Administrator, (Branch Manager/Front-desk Staff — currently limited), Teacher,
Parent/Guardian, Adult Student** (minors have no login). Outside a center: a **Platform Operator** who
runs the SaaS across all tenants, and **unauthenticated visitors** who browse a public school directory.

**What problem does it solve?**
It replaces paper/spreadsheets/chat with one system that automates the operational loop — *enroll →
schedule → take attendance → auto-deduct/expire the prepaid plan → notify the family* — and wires in a
manual (cash-friendly) money ledger and communication.

**Core user jobs.**
- Teacher: take attendance fast; flag session changes.
- Admin/Owner: run people, courses, schedule, plans, and money; act on "who needs attention today"; renew/approve; onboard people (incl. bulk import); manage the center and its Aulara subscription.
- Family (parent/adult student): see the child's schedule/attendance/plan; request renewals; stay notified.
- Owner: billing/plan, admin management, data export, offboarding.
- Platform operator: provision and bill tenants (separate surface).

**Most important workflows.**
Take attendance (W1) · enroll + set up a plan (W2) · renew (W3) · schedule/run sessions (W4) · record
money (W5) · bulk import (W6) · handle the growth gate (W7) · sign a center up (W8) · public directory
(W9). Attendance and the admin "attention feed" are the daily heartbeat.

**Constraints the designer must respect.**
Enforced role permissions (don't offer disallowed actions; cross-tenant = "not found"); **two distinct
money models** (family payments vs. the center's SaaS bill); **immutable/audited flows** (submitted
attendance, receipts, void-not-edit charges, confirm-then-commit imports); **hard gates** (growth limit,
one-live-plan-per-student, scheduling conflicts) as *stops* not warnings; **manual money** (no online
payments); **minors have no login**; **no open end-user self-registration**; fixed API contracts; a
data-protection posture (export/erase/PII-minimization); and graceful handling of auth refresh and rate
limits.

**What makes this product complex?**
It spans two audiences (tenant users + platform operator) and two money models; it has strong invariants
and correction flows instead of free edits; it has a large capability surface (scheduling depth, receivables
depth, commercial/entitlement layer) most of which the old prototype never addressed; and the role model
(7 tenant roles, some under-implemented) needs a clean UX translation.

**Opportunities for a better UX.**
Turn the admin's day into a prioritized "attention" experience rather than tables; make attendance and the
session-plan cause-and-effect effortless and mobile-first; cleanly separate the two moneys and progressively
disclose the ledger depth; reframe the growth gate as a positive upgrade moment; design the net-new
onboarding/public/commercial surfaces coherently; and reconcile the 7-role backend into a clear, humane
set of role experiences. **The designer has full creative freedom on visual and interaction design** — this
document fixes the product reality and constraints, not the look or the navigation.

---

*Sources: this project's codebase and its `docs/` (notably `FRONTEND_GUIDE.md`, `DASHBOARDS.md`,
`PERMISSIONS.md`, `DEMO.md`, `COMMERCIAL.md`, `ENTITLEMENTS.md`, `RECEIVABLES.md`, `FINANCE.md`,
`SCHEDULING.md`, `SUBSTITUTION`/`CORRECTIONS`, `EMAIL.md`, `SIGNUP.md`, `PUBLIC_DIRECTORY.md`, `IMPORT.md`,
`DATA_PROTECTION.md`, `TENANCY.md`, `SECURITY.md`), plus the conversation that built the public directory,
the bulk import, and the security/commercial layers. Where those sources disagree, the current backend
implementation is treated as the technical reality and the divergence is flagged (see §9 and the report).*
