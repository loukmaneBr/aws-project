# Coverage: organization-service (8087) — API → Frontend

**Generated:** 2026-10-05. **Fixed ("fix all miss"):** 2026-10-05 — see §7. **Backend:** the zip (`aulara-main (5).zip`), live in Docker. `GET http://localhost:8087/v3/api-docs` returns **72** operations; 1 is internal (`/internal/orgs/{id}/entitlements`) and is skipped, leaving **71**. **"Who can call it" comes from the controllers' source, and every access rule was checked live through the gateway as each demo role** (§5) — not from `docs/API_PERMISSIONS.md`, which still describes my earlier Phase L backend. The first pass of this document was a pure check (no code changed; §1–§6 describe what I found). The second pass fixed it: §7 says what was done, what changed in the backend (one, approved) and what was decided.

What the service is: the **registry of schools** — each school's profile, branding and campuses; its commercial standing with Aulara (plan band, subscription, invoices, usage); the **platform operator's console** (create and manage schools, signups, plans, directory, audit); the **public front door** (directory, pricing, self-service signup); and the owner's **data export and exit**. There are three audiences with three different rules: the platform operator (`PLATFORM_ADMIN`, a separate login), the school's own people (`/api/organization/**`, scoped to the signed-in school), and the public (no login).

---

## 1. Coverage table

Status: DONE / MISSING / N/A (the data is already delivered by another call). "Gated" says whether the UI shows each thing only to the people the server lets in.

### 1a. A school's own surface — `/api/organization/**` (the school is the caller's own; no path names another)

| Method | Path | Who can call it (zip) | `api/*.js` function | Screen(s) | Gated correctly in UI? | Status |
|---|---|---|---|---|---|---|
| GET | /api/organization | **Any signed-in school role** (all 7 got 200); platform token 403 | `getOrganization` | Settings → **School profile**, **Data & exit** | yes (tabs for owner / administrator only; reading is harmless) | DONE |
| PATCH | /api/organization | OWNER or ORG_ADMIN. Branding fields also need the owner's allowance (`adminsMayEditBranding`); only the owner can change that switch | `updateOrganization` | Settings → School profile (the same form the operator uses) | yes: branding disabled for a barred admin; the allowance switch only for the owner | DONE |
| GET | /api/organization/audit | OWNER or ORG_ADMIN (`entity`, `entityId`, `page`, `size`) | `listOrganizationAudit` | Settings → **Activity** | yes (owner and administrator only) | DONE *(was MISSING)* |
| GET | /api/organization/branches | Any signed-in school role | `listBranches` (`api/users.js`) | Branch filters on People, Classes, Class detail, Courses, Fees, Structure, class form | yes | DONE (read) |
| POST | /api/organization/branches | OWNER or ORG_ADMIN; `name` required (≤ 255), address ≤ 500; a name already used in the school is 409 | `createBranch` | sidebar → **Branches** → Add branch | yes (owner and administrator only) | DONE *(was MISSING)* |
| PUT | /api/organization/branches/{branchId} | OWNER or ORG_ADMIN; only the school's own campuses (another school's id → 404); replaces name, address and `active` together | `updateBranch` | Branches → Edit (rename, address, open / closed) | yes | DONE *(was MISSING)* |
| PUT | /api/organization/logo | OWNER or ORG_ADMIN (+ branding allowance); multipart, JPEG / PNG / WebP, ≤ 1 MB | `uploadOrganizationMedia('logo')` | Settings → School profile → Logo | yes | DONE |
| DELETE | /api/organization/logo | same | `removeOrganizationMedia('logo')` | same | yes | DONE |
| PUT | /api/organization/cover | same, ≤ 5 MB | `uploadOrganizationMedia('cover')` | Cover photo | yes | DONE |
| DELETE | /api/organization/cover | same | `removeOrganizationMedia('cover')` | Cover photo | yes | DONE |
| POST | /api/organization/gallery | same, ≤ 5 MB, up to 8 photos | `uploadOrganizationMedia('gallery')` | Gallery → Add photo | yes | DONE |
| DELETE | /api/organization/gallery/{file} | same | `removeOrganizationMedia('gallery')` | Gallery | yes | DONE |
| GET | /api/organization/subscription | **OWNER only** (administrator 403) | `getSubscription` | Settings → Plan & billing → Plan | yes (owner only) | DONE |
| GET | /api/organization/invoices | **OWNER only**; drafts are never shown | `listInvoices` | Settings → Plan & billing → Invoices | yes (owner only) | DONE |
| GET | /api/organization/usage | OWNER or ORG_ADMIN | `getUsage` | Plan & billing → Usage | yes | DONE |
| GET | /api/organization/plans | OWNER or ORG_ADMIN | `getPlanMenu` | Plan & billing → Plans | yes | DONE |
| POST | /api/organization/export | **OWNER only**, audited | `exportData` | Settings → Data & exit → Export school data | yes (owner only) | DONE |
| POST | /api/organization/offboard | **OWNER only**; records a request, deletes nothing | `requestOffboarding` | Data & exit → Request offboarding (type the slug to confirm) | yes (owner only) | DONE (not exercised — see §5) |

### 1b. The platform operator's console — `/api/platform/**` (PLATFORM_ADMIN only — except `login`, the one open call; every school role got 403 on every other call tried)

| Method | Path | `api/*.js` function | Screen(s) | Status |
|---|---|---|---|---|
| POST | /api/platform/login | `login` (`api/auth.js`) | Login → "Platform" | DONE |
| GET | /api/platform/stats | `getPlatformStats` | Platform overview (cards, alerts, queues) | DONE |
| GET | /api/platform/stats/growth | `getGrowth` | Platform overview (growth chart) | DONE |
| GET | /api/platform/audit | `searchAudit` | Audit log page; a school's Activity tab | DONE |
| GET | /api/platform/organizations/search | `searchSchools` | Schools, Public directory (server-side search, filter, sort, paging) | DONE |
| GET | /api/platform/organizations | — | — | N/A (the search call returns the same rows) |
| GET | /api/platform/organizations/{id} | — | — | N/A (the overview carries the organization) |
| GET | /api/platform/organizations/{id}/overview | `getSchoolOverview` | School detail (all tabs) | DONE |
| GET | /api/platform/organizations/{id}/usage | — | — | N/A (inside the overview) |
| GET | /api/platform/organizations/{id}/lifecycle | — | — | N/A (inside the overview) |
| GET | /api/platform/organizations/{organizationId}/subscription | — | — | N/A (inside the overview) |
| POST | /api/platform/organizations | `createSchool` | Schools → Add school | DONE |
| POST | /api/platform/organizations/{id}/owner | `provisionOwner` | Add school; Lifecycle → Add an owner | DONE |
| PATCH | /api/platform/organizations/{id} | `updateSchool` | School detail → Profile & branding | DONE |
| PATCH | /api/platform/organizations/{id}/slug | `changeSlug` | Profile & branding → slug | DONE |
| PATCH | /api/platform/organizations/{id}/status | `setSchoolStatus` | Schools row actions; Lifecycle → Suspend / restore | DONE |
| PATCH | /api/platform/organizations/{id}/directory | `controlDirectory` | Public directory page; Lifecycle | DONE |
| PUT / DELETE | …/{id}/logo, …/{id}/cover (4) | `uploadSchoolMedia`, `removeSchoolMedia` | Profile & branding → media | DONE |
| POST / DELETE | …/{id}/gallery, …/{id}/gallery/{file} (2) | same | same | DONE |
| POST | …/{id}/offboard/confirm | `confirmOffboarding` | Lifecycle → Offboarding | DONE |
| POST | …/{id}/purge | `purgeSchool` | Lifecycle → Offboarding | DONE |
| PUT | …/{organizationId}/subscription/band | `assignBand` | Plan & billing → Change plan | DONE |
| PUT | …/subscription/interval | `setBillingInterval` | Billing cadence | DONE |
| POST | …/subscription/intro-price | `setIntroPrice` | Introductory price | DONE |
| POST | …/subscription/suspend, /restore, /cancel (3) | `suspendSubscription`, `restoreSubscription`, `cancelSubscription` | Subscription decisions (a reason is required) | DONE |
| GET | …/{organizationId}/invoices | `listInvoices` (platform) | Plan & billing → Invoices | DONE |
| POST | …/invoices, …/invoices/{id}/issue, /pay, /void (4) | `draftInvoice`, `issueInvoice`, `markInvoicePaid`, `voidInvoice` | Draft invoice; row actions | DONE |
| GET | /api/platform/plans | `listPlans` | Subscription plans; band pickers | DONE |
| POST | /api/platform/plans/{planId}/bands | `createBand` | Plans → Add band | DONE |
| PATCH | /api/platform/plans/bands/{bandId} | `editBand` | Plans → edit | DONE |
| POST | …/bands/{bandId}/default, /retire (2) | `setDefaultBand`, `retireBand` | Plans row actions | DONE |
| GET | /api/platform/signups | `listSignups` | Signup requests | DONE |
| POST | /api/platform/signups/{id}/verify, /approve, /reject (3) | `verifySignup`, `approveSignup`, `rejectSignup` | Signup requests row actions | DONE |

### 1c. The public front door — no login

| Method | Path | `api/*.js` function | Screen(s) | Status |
|---|---|---|---|---|
| GET | /api/public/schools | `listPublicSchools` | Landing → Our Schools (search, city, level) | DONE |
| GET | /api/public/schools/{slug} | `getPublicSchool` | `/schools/:slug` | DONE |
| GET | /api/public/schools/{slug}/login | `getSchoolForLogin` | Login → school picker | DONE |
| GET | /api/public/media/schools/{slug}/{file} | (the image URLs the other responses carry) | School pictures everywhere | DONE |
| GET | /api/public/pricing | `getPublicPricing` (`api/pricing.js`) | Landing → **Pricing** (monthly / yearly switch) | DONE *(was MISSING)* |
| POST | /api/signup | `registerSchool` | **`/signup`** ("Register your school"; buttons in the navbar and the Pricing section, a link on the login page) | DONE *(rebuilt 2026-10-08, see §8)* |
| POST | /api/signup/verify | `verifySignupToken` | **`/verify?token=…`** (the page behind the emailed link) | DONE *(rebuilt)* |
| POST | /api/signup/resend | `resendVerification` | "Request received" screen (60 s wait) and the invalid-link page | DONE *(rebuilt)* |

**Totals (71) after the fixes: 66 DONE, 0 MISSING, 5 N/A** (the 5 are reads the school overview already carries). The Contact form on the landing page is not an endpoint of this service and stays as it is, by your decision (§7).

---

## 2. Request/response shape check

Compared with the live OpenAPI schemas field by field.

- **School profile** (`OrganizationResponse` ↔ `UpdateOrganizationRequest`): the form reads and sends exactly the schema's fields (name, timezone, tagline, description, founded year, city, country, address, phone, email, website, public-directory switch, levels, highlights, theme / brand colour, accent colour, `adminsMayEditBranding`) with the same limits (e.g. highlights ≤ 8, year 1800–2100). Server limits that the form does not repeat show as the server's own field errors (I saw `brandColor: size must be between 0 and 7`).
- **Plan, usage, invoices:** `SaasSubscriptionResponse`, `UsageResponse`, `TenantPlansResponse`, `InvoiceResponse` are read as defined; `introPrice` / `introPriceUntil` and the discount lines are handled. Money is shown with the school's currency (DZD).
- **Platform console:** `SchoolRow`, `SchoolOverview` (organization, subscription, usage, owner, lifecycle, slug history, recent activity), `PlatformStats` (+ alerts), `GrowthPoint`, `AuditRow`, `SignupRow`, `PlanResponse` / `PlanBandResponse` match what the screens read; the requests (`CreateOrganizationRequest`, `ProvisionSchoolOwnerRequest`, `SetIntroPriceRequest`, `DraftInvoiceRequest` with percent **or** amount, `DirectoryControlRequest`, band requests, `ReasonRequest`) match what `api/platform.js` sends. The numbers on the Platform overview equal the `/stats` answer exactly (11 schools, 2,284 users, DZD 156,666.66 a month).
- **Not read:** `Entitlements` (internal only); `PageResponseSchoolRow` / `AuditPage` are consumed through the shared table and audit components.
- **No SHAPE MISMATCH found.** The two display problems in §4 (times, "Trial ends") are about how a correct value is shown, not about a wrong field.

---

## 3. Per role: should vs. does

| Role | Should be able to do (zip, live-checked) | UI offers |
|---|---|---|
| **Public visitor** | Browse the directory and a school's public page; resolve a school for login; read the **public price list**; **ask to join** (register, confirm the email; the platform operator then accepts or refuses — §8). | Directory, school page and login: yes. Price list and registration: built (§8). |
| **PLATFORM_ADMIN** | Everything under `/api/platform/**`. | The whole console: overview, schools (list and 5-tab detail), signup queue, plans, directory control, audit. Complete. |
| **OWNER** | Edit profile and branding; let administrators edit branding; read the subscription, usage, plan menu and invoices; read the school's audit trail; manage campuses; **export all data**; **ask to leave**. | Everything, including **Campuses** and **Activity** (added in §7). |
| **ORG_ADMIN** | Profile and branding (unless barred), usage, plan menu, audit trail, campuses. Not subscription, invoices, export or leaving. | Profile and branding, usage and plans: yes, correctly without subscription and invoices. **Campuses and Activity: added in §7.** |
| **BRANCH_MANAGER / STAFF / TEACHER / PARENT / STUDENT** | Read the school's name and campuses only. | Campus filters; no school settings (correct). |

---

## 4. Findings — fix list, most important first (the first-pass findings, kept as written; §7 says how each one ended)

1. **A gap in MY messaging work: the owner's export and the offboarding purge ignore conversations and messages.** The export bundle's notification-service section holds only `notifications` (110 rows), `notification_preferences` and `organizations_ref` — I ran it (§5). The purge (`OrgPurgeService`) deletes the same collections and nothing else, so after a school is offboarded and purged its **private conversations and messages stay in MongoDB forever**. The Data & exit tab even promises "messages" in the export. I should have added both when I built messaging; I did not. **Fix (backend, needs your approval):** add `conversations` and `messages` to `OrgExportService` and `OrgPurgeService` in notification-service, with unit tests, and restart that one service. What this means today: a school's conversations are missing from its export, and would outlive its purge. They are not readable by anyone outside the two people in each conversation (every read is scoped to the school and the participant).
2. **MISSING — the public signup front door** (`POST /api/signup`, `/verify`, `/resend`). Backend (read from the source and probed with empty or bogus input only — I did not run a real signup, which would create a school): an owner gives school name, slug, time zone, own name, email and password; a bad slug is 400, a slug in use 409 `slug_taken`, a throw-away email domain 400, a bad time zone 400; an emailed link activates the school (or, with approval on, parks it for the operator). **Approval is on in this deployment** (`AULARA_SIGNUP_REQUIRE_APPROVAL=true`), so a verified school waits in the Signup requests queue, which already works — but nothing feeds it from the website. Needed: a "Start your school" page, a "check your email" state with resend, and a `/verify?token=…` page. **Two things outside the code:** the emailed link is built from `aulara.signup.verify-link-base`, which defaults to `https://app.aulara.app/verify` — it must point to this app's `/verify` (a setting on organization-service, not a code change); and **email is switched off in this deployment**, so a new owner never receives the link here (the operator's "Verify email" button in Signup requests is the workaround). The public `resend` is deliberately not an oracle: it answers "pending" for any slug.
3. **MISSING — campus management** (`POST` and `PUT /api/organization/branches`). Today campuses can only be read (filters); an owner or administrator cannot add one, rename it, set an address or close it. A campus cannot be deleted, only closed (`active: false`), and closed campuses already show as "(closed)" in the filters. Frontend only: a "Campuses" section (Settings, or the Structure page — your open "fix structure page" ask may be the better home).
4. **MISSING — the school's own audit trail** (`GET /api/organization/audit`). Owners and administrators can see what the platform and the owner did to the school (status changes, invoices, exports — it has the entry for my export). The shared `AuditTrail` component takes this exact shape, so it is a small frontend piece (an "Activity" tab in Settings).
5. **WRONG (display) — every organization-service time is an hour early.** The service stores UTC and sends it with no offset (`2026-10-05T05:01:38`); the browser reads that as local time (UTC+1 here). Seen: my export at 06:01 showed "5 Oct, 05:01". Affects the audit log, last export, signup times, offboarding dates, invoice dates. Same fix as for messages: mark the `…At` fields of `api/platform.js` and `api/organization.js` as UTC (`utils/serverTime.js` already exists). Frontend only.
6. **MISSING — the public price list** (`GET /api/public/pricing`: SMALL 50 students / 10 teachers, DZD 8,000 a month or 80,000 a year; MEDIUM 150 / 30, 18,000 / 180,000; LARGE 400 / 80, 40,000 / 400,000). A Pricing section on the landing page with a monthly / annual switch, leading to the signup page.
7. **MOCK — the public site tells visitors things that are not true.** (a) The **Contact form** pretends to send ("Message sent — our team will reply within one working day") with a timer and no request; the backend has **no contact endpoint**. (b) The landing hero shows **"4,200+ Students Enrolled"** and **"98% Satisfaction Rate"**, invented figures in the code (the live platform has 1 student with an active enrollment). (c) The contact panel has a placeholder address, phone and a "Map placeholder". **What is missing from the backend: a contact-message endpoint** (or a mail address you want shown instead). Options for you: replace the form with the real onboarding path (the signup page) and a "hello@" mail link; drop the two invented figures and keep the live school count.
8. **WRONG (display) — "Trial ends 24 Oct 2026" is shown on an Active subscription** in the operator's school Overview and Plan & billing tabs (the owner's own tab already hides it unless the status is TRIALING). Frontend, two lines.
9. **Copy — "Students 1 / 400"** in Usage means **students with an active course enrollment** (the service counts those, and course-service confirms the figure: 1), not the 159 student accounts. Teachers are counted as accounts (12). The line should say so ("with an active enrollment"), otherwise an owner will think the figure is broken.

**Backend facts worth knowing (not defects to fix now):**
- A school's plan cannot be changed by the school: only the platform operator changes band, interval, intro price, suspension. The Plans card says "contact Aulara".
- Closing a campus is the only removal; it does not move or delete its classes.
- The invoice list never shows drafts to the owner; the owner cannot pay online (no payment gateway anywhere).
- The offboarding request, the operator's confirmation (archives and locks everyone out), and the purge after the retention window are all real; **purge is irreversible**.
- `/api/organization/branches` and the school's name are readable by parents and students (the campus names are not secret).
- Platform audit action strings are "METHOD path-template" using the controllers' own variable names (`{organizationId}` vs `{id}`); the audit page already translates them.

---

## 5. Live verification (through the gateway and the browser, 2026-10-05)

**Access matrix — every cell checked with a real token** (owner, administrator, branch manager, front desk, teacher, parent, student, platform operator):
- *School reads:* `GET /api/organization` and `/branches`: 200 for all seven school roles, 403 for the platform token. `/usage`, `/plans`, `/audit`: 200 for owner and administrator only. `/subscription`, `/invoices`: **owner only** (administrator 403).
- *School writes, refused:* `PATCH /api/organization`, `POST /branches`, `PUT /branches/1`, `POST /export` and `DELETE /cover`: 403 for branch manager, front desk, teacher, parent, student and the platform token. Real multipart uploads (a 1×1 PNG) to `PUT /logo` and `POST /gallery` by the same five school roles: 403 each.
- *Platform:* all 13 read endpoints tried answered 200 only to the platform token; owner, administrator, teacher and parent got 403 on every one; owner and administrator also got 403 on `PATCH …/status`, `POST /plans/{id}/bands` and `POST /signups/{id}/approve` (empty bodies, so nothing could have changed).
- *Public:* `/pricing`, `/schools`, `/schools/horizon-academy`, `/schools/horizon-academy/login` 200; an unknown slug 404. `POST /signup` with `{}`: 400 listing all six required fields; `/verify` with a bogus token: 400 `verification_expired`; `/resend` for an unknown slug: 202 `pending_verification` (no oracle).
- *Allowed writes (nothing changed):* the administrator and the owner each `PATCH`ed the tagline to its current value (200); the administrator `PUT` the main campus with its own values (200); the platform `PATCH`ed a school's directory control to its current state (200). Validation: an empty campus is 400 `name must not be blank`; a bad brand colour is 400.
- *Tenant isolation:* the administrator `PUT` another school's campus (id 3, Lycée Les Cèdres): **404**, and that campus was unchanged afterwards.

**Owner data export (run once, on purpose):** 200, 398,915 bytes, 1,662 rows across 7 services — and the notification-service section contains no conversations or messages (finding 1). It left one audit entry ("owner exported organization data") and set "last exported" on Horizon Academy; neither can be undone.

**UI, tested live in the browser pane:**
- *Administrator:* Settings shows School profile (all fields, colours, logo / cover / gallery) and Plan & billing (Usage 1/400 and 12/80, the three-band plan menu with "Your plan" on LARGE) — and, correctly, no Plan card, no Invoices, no Data & exit.
- *Owner:* Plan & billing adds the Plan card (LARGE, DZD 40,000 / month or 400,000 / year, Annual, period ends 9 Nov 2026) and Invoices (10 Nov 2025 → 9 Nov 2026, DZD 400,000, Paid); Data & exit shows the export and the offboarding request (not used).
- *Platform operator:* Platform overview (numbers equal the API), Schools (11 schools, filters, paging), a school's Overview / Plan & billing / Lifecycle & support (my export showed as "last exported"), Signup requests (one school awaiting review), Subscription plans (three bands, SMALL is the default), Public directory (10 schools, Horizon "Featured"), Audit log.
- *Public site:* the landing page's school list and hero.

**Not tested:** the platform's *allowed* writes (create school, owner, status, band, interval, intro price, suspend / restore / cancel, invoices, plans and bands, signups verify / approve / reject, slug, media, offboard confirm, purge) — they change shared data and several cannot be undone; the audit log shows most of them ran successfully on 24 Sept (created school, owner, status changes, invoice draft / issue / pay, band change, directory, signup verification), but I did not re-run them against this backend today. The owner's offboarding request (it cannot be taken back by the owner). A real signup (there is no screen). French and Arabic rendering of these screens. Branch manager, front desk, teacher, parent and student were checked through the API only.

**Test data left behind:** the one export audit entry and "last exported" stamp on Horizon Academy; nothing else (every write was a no-op).

---

## 6. What is left (first pass)

Superseded by §7: the decisions were taken and the fixes made.

---

## 7. Second pass — "fix all miss" (2026-10-05)

**Decisions you gave:** backend export / purge fix — yes; Contact form — keep as it is; invented hero figures — remove; verify-link setting — "build the page only" (not changed). **Afterwards you said schools cannot sign themselves up — only the platform operator adds a school, and its members just sign in — so the signup and verify pages were removed again (below).**

| # | Finding | Outcome |
|---|---|---|
| 1 | Export and purge ignore messaging | **FIXED in the backend (approved).** `OrgExportService` and `OrgPurgeService` (notification-service) now export and erase `conversations` and `messages`. Three unit tests, including a **completeness guard** that scans every Mongo collection with an `organizationId` and fails the build if one is missing from the export or the purge. Only notification-service was rebuilt and restarted; the Testcontainers integration suites were **not** run. Live: the internal export for Horizon now holds 4 conversations and 9 messages (it had none); the purge, run for a made-up organization id with 1 conversation and 2 messages inserted for the test, erased exactly those and left Horizon's 4 and 9 alone. |
| 2 | Public signup | **BUILT, then REMOVED at your instruction** (schools are created only by the platform operator; members only sign in). `/signup` and `/verify` now show "Page not found", the navbar and the Pricing section have no signup button, and the signup strings were deleted. Pricing keeps only a plain line: "Schools are set up by the Aulara team. Already part of a school? Sign in." |
| 3 | Branches (called campuses until 2026-10-08) | **BUILT:** sidebar → Branches, owner and administrator only (add, rename, address, close / reopen; a closed branch stays listed). It was a Settings tab before. |
| 4 | School activity | **BUILT:** Settings → Activity (shared audit component; the platform's own actions read "The platform"). |
| 5 | Times an hour early | **FIXED:** `api/platform.js` and `api/organization.js` read every answer through `utcStamps` (the data export file is left untouched). Verified live: the owner's export now reads 06:01 (it read 05:01), the operator's school page and audit log are +1 h too. |
| 6 | Public price list | **BUILT:** Landing → Pricing, with the live bands and a monthly / yearly switch ("save 17%" is computed from the server's prices). |
| 7 | Contact form and invented figures | **Contact form: left as it is, by your decision — it still shows "Message sent" and sends nothing** (the backend has no contact endpoint; the address, phone and "Map placeholder" are unchanged). **The two invented hero figures are removed, and afterwards you asked for the last two boxes to go as well** (the "Partner Schools" count and the "Active Schools" badge on the photo): the hero now carries no figures at all, only the headline, the text and the two buttons. |
| 8 | "Trial ends" on active subscriptions | **FIXED** in the operator's Overview and Plan & billing tabs: shown only while the subscription is TRIALING (checked: Horizon, active, no longer shows it; MSM School, on trial, still does). |
| 9 | "Students 1 / 400" | **FIXED (wording):** "Enrolled students" in the owner's Usage, the operator's Overview, Plan & billing, the Schools list and the Platform overview, with a sentence saying that accounts without an enrollment do not count. |

**What the owner's export now means for privacy:** the export is the owner's, and it now contains **every private conversation of the school** (both people's words). Until now an administrator could not read other people's conversations, and still cannot through the app; the owner can now obtain them through the export. The Data & exit text already promised "messages". If you would rather exclude the message bodies from the export, that is a one-line change.

### Signup and verify — what was built and tested before it was removed (kept for the record; none of it is in the app now)
- **Form:** school name, school address (filled from the name until edited; 3–50 lowercase letters, digits, hyphens), time zone (the browser's by default), your name, email, password (≥ 8). Server refusals land on the field they are about: address already used (409) → "This address is already taken"; throw-away email (400) → "Use your own email address…"; bad address or time zone (400) → the server's message; too many tries (429); a failed owner creation (502) → "Please try again".
- **After sending:** "Check your inbox" with the address, a note that the platform may review new schools, and "Send the link again" after a 60 s wait. **Verify page:** redeems the token once; `trialing` → "Your school is ready" with a sign-in button, `pending_review` → "Address confirmed… waits for the platform", a used or unknown link → "This link does not work" with a box to ask for a new link by the school's address.
- **Live, against the real backend:** address in use → 409 and the right message, nothing created; throw-away email → 400 and the right message; **one real throwaway signup** (school "zz-coverage-test"): it appeared in the operator's Unverified queue with the right time, I marked its email verified (it moved to Awaiting review), then **rejected it, which removed the school completely** (no school, no public page, signup list back to Prometheus Academy only); the invalid-token path (400) showed "This link does not work" and called the server exactly once.
- **Not tested for real:** the verify page's two **success** screens were checked with the server's answer **simulated in the browser** (nothing sent). A genuine token is only in the email, and email is off here; setting a known token directly in the database was refused by the safety check, and I did not look for another way. The **resend** button itself (after its 60 s wait) was not pressed. Arabic: the pricing section and navbar were viewed right-to-left; signup and verify were not.

### Campuses — tested live (owner)
A duplicate name ("Main campus") → "Another campus of your school already has this name" (409), nothing created; adding "ZZ Test Campus" worked and showed in the list with a toast; editing it to closed showed the **Closed** badge after the list reloaded. **Campus changes are not recorded in the school's Activity trail** (it only holds status changes and exports): that is how the backend is, not the screen.

### Other things found while testing
- **A bug of mine from the notification round, now fixed:** the bell's unread-count hook ran for the platform operator before the "no bell for the operator" check, so every operator page asked `GET /api/notifications/unread-count` and got a 403 (a failed request every minute and a console error). The hook is no longer started for the operator (checked: no such request any more).
- **A React key warning fixed:** the "Plans" table in Settings had no row key (its rows have a `code`, not an `id`).
- **The first signup after a quiet period can fail with 502 `owner_provisioning_failed`.** In my test the call from organization-service to user-service was cancelled by its 3-second timeout; the form said "Please try again" and the second attempt worked. **Backend side effect worth fixing:** the first attempt had in fact created the owner account in user-service, but signup then removed the school, so an **orphan inactive OWNER account** (user 2290, `zz.owner@example.org`, organization 14 which no longer exists) is left in user-service. A retry creates a second, separate account and is cleaned up properly. The orphan cannot be removed from the app and a direct database change was not allowed, so it stays; it is inactive and belongs to no school. A fix would be for organization-service to ask user-service to clear pending owners of the removed school in that failure path too, or to give the call a longer timeout.
- **Test data left behind:** the inactive orphan owner above; a closed campus "ZZ Test Campus" in Horizon Academy (campuses cannot be deleted); the owner's export audit entry and "last exported" stamp (from the first pass); a no-op directory change on MSM School in the operator audit log. The throwaway school and its good signup owner were removed.

---

## 8. Final decision (2026-10-08): schools register, the platform owner decides

You first said schools cannot sign themselves up (so the pages were removed, §7), then asked for a **signup button where a school registers and the platform owner accepts or refuses it**. The backend already has exactly that flow, so nothing in the backend changed (the open `/api/signup` routes at the gateway are needed by it and stay; closing them, which I had offered, is withdrawn).

**The flow:** (1) "Register your school" (navbar, Pricing section, login page) → `/signup`: school name, address (filled from the name), time zone, the registrant's name, email and password → `POST /api/signup`. The registrant becomes the school's **owner**. (2) "Request received" screen, with "Send the link again" (60 s wait). (3) The owner opens the emailed link (`/verify?token=…`) → `POST /api/signup/verify`; with approval switched on (it is: `AULARA_SIGNUP_REQUIRE_APPROVAL=true`) the school then waits, inactive. (4) The platform owner sees it under **Signup requests** (the tabs now show how many wait: "Awaiting review", "Unverified"). (5) **Approve** (optional note; starts the trial, the owner can sign in) or **Reject** (a reason is required; the school and its owner account are removed).

**Tested live against the real backend:** the buttons on the landing page (navbar and Pricing); a real throwaway registration ("ZZ Register Test School") — the request screen, the request appearing in the operator's Unverified tab with the right time, "Mark email as verified" moving it to Awaiting review (counts 1/1 → 2/0), the pending applicant unable to sign in (401) and not in the public directory, then **Reject with a reason**: the toast, the request gone, the school gone (404) and **the owner account gone too**. Earlier in this session: address already used → 409 and the right message; throw-away email → 400 and the right message; an invalid link → "This link does not work", asked once.

**Not tested:** **Approve** (it would create a permanent live school that cannot be deleted from the app — only offboarded and purged); the verify page's two success screens against a real token (email is off, so no token can be obtained; checked earlier with the answer simulated in the browser); the resend button after its wait; Arabic and French rendering of the new pages (all strings are translated).

**Limits of the backend you should know:**
- **Email is switched off in this deployment**, so the confirmation link and the "approved" / "refused" emails are never sent. The flow works only if you use **Mark email as verified** yourself; the applicant is not told the decision (there is no status call for the applicant, they simply try to sign in).
- The person who registers is an **owner**, not an admin.
- The first registration after a quiet period can fail once with "please try again" (a timeout between two services); the retry works. That timeout once left an orphan inactive owner account behind (user 2290, see §7); this time none was left.

---

## 9. Notifications for the platform owner (2026-10-08)

**Is there an API?** Not a notification inbox: the school notification endpoints (`/api/notifications/**`) refuse the platform token (403) and no platform-level notification endpoint exists in any service. What the backend does have is a live **alerts feed** in `GET /api/platform/stats` (`alerts[]`: past-due subscriptions, suspended schools, signups waiting for review, trials ending, requests to leave) plus the queue counters (`pendingReview`, `unverifiedSignups`, `offboardingRequests`). It is worked out when asked: no read/unread, no history.

**What was built on it:** a **Notifications** entry in the platform owner's sidebar (second item, after Dashboard) opening `/app/platform-notifications`: one row per alert (most serious first, then oldest first), each opening the right place (a school, or the Signup requests page), plus a row for signups that have not confirmed their email (from the counter; it opens the Unverified tab, `/app/signups?state=UNVERIFIED`). The bell in the top bar, which was hidden for the platform owner, now shows how many things need attention and links to the page. Refreshed every minute and when the tab becomes visible; a Refresh button. The dashboard's "Needs attention" uses the same wording. The Signup requests tabs show how many requests wait in each.

**Tested live:** the bell showed 3 and the page listed exactly the 3 alerts the API returns (Oasis past due, Sahara suspended, Prometheus signup waiting); a new registration (sent through the signup call) made a fourth entry appear ("Signups waiting for email confirmation"), the bell went to 4, the link opened the Unverified tab, and refusing the throwaway removed it again (bell back to 3, nothing left behind). **Not tested:** the Trial-ending and Offboarding entries (no school is in those states), French and Arabic rendering of the page (all strings are translated).


## 10. The platform owner sends notices to schools (2026-10-08)

**Was there an API?** No — §9 found no way for the platform to write to anyone, so this one was built (backend edit #7, asked about and approved first; listed in `BACKEND_CHANGES.md`).

**Backend.** `POST /api/platform/notices` in organization-service, PLATFORM_ADMIN only (the existing `PlatformAuthFilter` covers everything under `/api/platform/**`; every school role gets 403, no token 401). Body: `type` (INFO / WARNING / ALERT), `title` (≤ 100), `message` (≤ 2000) and **either** `allSchools: true` **or** `organizationIds` — never both and never neither (400). "All schools" means the **live** ones: trial, active, past due. Naming a school that is unknown or not live (suspended, archived, awaiting signup) is refused up front with its slug in the message, and nothing is sent. For each school organization-service calls notification-service `POST /internal/notices` (a trusted-network seam, not routed by the gateway: 404 through it), which finds that school's **owners and administrators** through the people directory and creates one notification each, titled "Aulara platform: <title>". Nobody else in the school gets it. One school failing is **reported, not fatal**: the answer is `{ schools, recipients, failed: [{ organizationId, slug, reason }] }` and the others still get it. The send is recorded in the platform audit trail ("POST notices": title, people, schools, failures).

**Frontend.** A **Send notice** button on the platform owner's Notifications page opens a dialog: every live school, or schools picked by name (live ones only, searched on the server), kind, title, message. It always asks first ("cannot be recalled"). If some schools failed, the dialog stays open and lists them with **Try those schools again**. The audit page labels the action "Notice sent to schools". The bell of the school's owner and administrators shows it as "Aulara platform: …", with the right time (UTC stamps are converted).

**Tested live (2026-10-08).** No token 401; org admin, teacher and parent tokens 403; neither / both / bad kind / blank title / 101-character title / suspended school / unknown school all 400 with nothing sent; internal route through the gateway 404. A real send to Horizon Academy and ENSG School answered `{schools: 2, recipients: 3, failed: []}` — Horizon's one owner and one administrator and ENSG's one owner, exactly the owners and administrators of the two schools; the Horizon teacher, parent, staff member and branch manager got nothing. The very first attempt after the restart answered `{schools: 0, recipients: 0, failed: both}` — notification-service's first call to user-service timed out on its 1-second limit, the known cold-start effect — and was reported per school instead of failing the request; the retry succeeded. In the browser: empty form shows the required-field errors, "Choose schools" with none chosen is refused, a send to ENSG School showed "Notice sent to 1 people in 1 school(s)", the ENSG owner's bell and Notifications page showed both notices, and the audit log listed each with its counts.

**Not tested live:** "every live school" (it would put a notice in the bell of every school's owner and administrator in the demo data; the unit test pins that it asks only for trial, active and past-due schools) and the partial-failure dialog (the unit test pins that one failing school does not stop the others and is listed).

**Leftovers in the demo data:** two notices in the Notifications of Horizon's owner and administrator and ENSG's owner ("Notices from the platform team" to all three, "Test notice" to ENSG's owner), and ten rows in the platform audit log from these tests (seven of them 400 refusals). A notification cannot be recalled by design.
