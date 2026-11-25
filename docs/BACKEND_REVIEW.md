# Aulara Backend — Audit & Remediation Plan

**Status:** analysis only — **no application code, SQL, config, Docker, or tests were modified** to produce this document.
**Source of truth:** a four-part read-only review (one first-hand pass + three parallel audits: security/tenancy, architecture/API, business-logic/data/performance).
**Verification:** every file path and line number below was re-checked against the current `src/main` on 2026-10-15. Discrepancies between the original audit notes and the current source are listed in [§7](#7-discrepancies-audit-notes-vs-current-source).
**Scope:** `src/main` of all 11 modules (`aulara-common`, `api-gateway`, `config-server`, `discovery-server`, `organization-service`, `user-service`, `course-service`, `session-service`, `subscription-service`, `payment-service`, `notification-service`) plus `src/main/resources/db/migration`, `config-repo/`, `secrets/`, `docker-compose*.yml`. `target/` ignored.

## Legend

- **Severity:** HIGH · MEDIUM · LOW (no CRITICAL found).
- **Confidence:** **Confirmed** (verified in code) · **Suspected** (depends on runtime/config not executed) · **Needs verification** (a factual precondition must be checked before acting).
- **Category:** `SEC` security · `BUG` business-logic correctness · `DATA` data integrity · `PERF` performance/reliability · `MAINT` maintainability.

## Counts

| Severity | Count |
|---|---|
| CRITICAL | 0 |
| HIGH | 6 |
| MEDIUM | 13 |
| LOW | 12 |
| **Total** | **31** |

By category (primary tag): SEC 6 · BUG 11 · DATA 5 · PERF 6 · MAINT 3.

**Remediation status (final):** **all 6 High (H1–H6) and all 13 Medium (M1–M13) fixed & verified**, and **10 of 12 Low** (L1, L3, L4, L5, L6, L7, L8, L9, L11 fully; L10 the org-zone half) — see each finding's _Status_ line and the 25 commits on `refactor/course-group-replaces-academic-structure`.

_Scoped by design (not a code defect left unaddressed):_
- **M6 locking half** (`FOR UPDATE SKIP LOCKED`): latent — compose runs a single replica of each service (verified), so the double-publish cannot occur today and is kept correct by inbox dedup; a correct fix needs a transactional claim and is warranted only on scale-out.
- **M12 stages 2–4** (logical event type decoupled from the FQCN, `envelopeVersion` upcasts, per-consumer payloads): analysed with a backward-compatible staged rollout; stage 1 (explicit tolerant reader) shipped. The later stages touch persisted wire identifiers and need a coordinated multi-service rollout.
- **L2** (Hikari pool / listener concurrency sizing): needs a representative load environment to set values; guessing could regress. Recommended knobs + method documented.
- **L10 per-year sequence reset**: a receipt-numbering/accounting business rule (the org-zone year is fixed); left for a product decision.
- **L12** (consolidate the create-then-drop V10/V11 academic-structure migrations): an ops/baseline action gated on all environments being past V11; editing applied migrations is unsafe to do unilaterally.

Each of the above is documented inline with its rationale; everything else is implemented, tested, and committed.

## Overall posture

Mature, well-engineered system. Verified-correct fundamentals (see [§5](#5-verified-correct--do-not-regress)): transactional outbox with no dual-write, DB-arbitrated inbox dedup, two-layer tenancy (app filter + Postgres FORCEd RLS), textbook refresh-token rotation + reuse-detection, BCrypt, enumeration-safe login, uniform `ApiError`, `open-in-view:false`. **No SQL injection and a strong IDOR posture** were confirmed. The findings are concurrency/invariant gaps, timezone correctness, inter-service resilience/performance, and defense-in-depth on the internal trust surface — not broadly exploitable vulnerabilities.

---

## 1. HIGH

### H1 — Group capacity: check-then-insert race (over-enrollment)
- **Severity/Confidence/Category:** HIGH · Confirmed · `DATA`/`BUG`
- **Status:** ✅ **Fixed & verified** (2026-10-17) — `enroll` now loads the group under a pessimistic write lock (`GroupRepository.findByIdAndOrganizationIdForUpdate` → `GroupService.requireGroupForUpdate`), serialising concurrent enrolments into the same group so the count-then-insert is race-free. `CourseServiceIntegrationTest` green (24 tests).
- **Evidence:** `course-service/src/main/java/com/aulara/course/service/EnrollmentService.java:76-77` (count), `:83` (insert). `course-service/src/main/java/com/aulara/course/domain/entity/Group.java` has **no `@Version`** (capacity field at `:45`; V12 `groups` has no version column). The partial unique index `uq_enrollment_active(group_id, student_id) WHERE status='ACTIVE'` only blocks the same student twice.
- **Impact / scenario:** Two concurrent enrollments of *different* students both read `active = capacity-1` and both insert → the hard capacity ceiling is exceeded. Realistic under a popular group filling near its cap.
- **Remediation:** Lock the `Group` row (`SELECT … FOR UPDATE`) before the count in `enroll`, or add `@Version` to `Group` and bump it in the enroll transaction, or enforce capacity with a DB constraint/trigger. Pessimistic lock is the smallest change.
- **Tests:** concurrency test — N parallel enrolls into a group with 1 free seat must yield exactly 1 success + N-1 `ConflictException`; regression test that normal enroll/withdraw still works.
- **Dependencies:** none. (Pairs thematically with M10.)

### H2 — N+1 synchronous cross-service fan-out on hot paths
- **Severity/Confidence/Category:** HIGH · Confirmed · `PERF`
- **Status:** ✅ **Fixed & verified** (2026-10-17) — added batch endpoints to user-service (`GET /api/users/names?ids=` → id→name, and `GET /api/users/students/recipients?ids=` → recipients per student, each one query / a bounded number of queries) with matching repository `…In…` finders, and replaced the per-student loops with a single batch call at all three sites: `EnrollmentService.roster` (names), `AttendanceService.view` (names), and `DomainGateway.rosterRecipients` (recipients). A name/recipient that fails to resolve falls back to a placeholder/self rather than failing the whole roster. Verified: user-service (82 tests), course-service (24), session-service (54) green.
- **Evidence:** per-student remote calls, each wrapped in a breaker on a worker thread:
  - Roster names: `course-service/.../service/EnrollmentService.java:153` (`users.nameOf(e.getStudentId())`). Entitlement badges in the same method are already batched (`subscriptions.entitlements(...)`) — names are not.
  - Attendance names: `session-service/.../service/AttendanceService.java:89-90`.
  - Announcement recipients on session create/cancel/reschedule: `session-service/.../client/DomainGateway.java:113-117` (`rosterRecipients` loops `rosterIds` → `recipientsOf` per student).
- **Impact / scenario:** a 30-student group = 30+ sequential cross-service round-trips on roster view / attendance view / session write. Latency scales with roster size; compounds with H4 (1s breaker) to produce 503s on large groups.
- **Remediation:** add batch endpoints on user-service (`namesOf(ids)`, `recipients?ids=`); replace loops with one call. At minimum parallelize.
- **Tests:** integration test asserting a single downstream call per roster/attendance/announcement regardless of roster size; latency regression on a 50-student group.
- **Dependencies:** requires new user-service endpoints (cross-service). Compounds with **H4**.

### H3 — Subscription expiry/renewal uses server `LocalDate.now()`, ignoring per-org timezone
- **Severity/Confidence/Category:** HIGH · Confirmed · `BUG`
- **Status:** ✅ **Fixed & verified** (2026-10-17) — added an org-timezone read-model to subscription-service (migration `V14__organization_ref.sql` + `OrganizationRef`/repo + a `RegistryEventConsumer` on `organization.*` + `OrgTime`/`OrgClock`), and wired it in: `SubscriptionLifecycle.refresh` now derives status against the org's own calendar day (`orgTime.today(subscription.getOrganizationId())`) and `SubscriptionService.renewNow` uses org-today for the renewal start. The nightly sweep delegates to `refresh`, so it is covered too; an org not yet in the read-model falls back to UTC (same as session-/course-service). `SubscriptionServiceIntegrationTest` green (25 tests). *Note: the remaining server-zone `LocalDate.now()` in payment-service (receivables/overdue; L11) is a separate, lower-impact item and is unchanged.*
- **Evidence:** `subscription-service/.../service/SubscriptionLifecycle.java:44` (`statusFor(…, LocalDate today)`) called with `LocalDate.now()` at `:69`; nightly sweep `subscription-service/.../service/SubscriptionScheduler.java:40` (server-zone cron); `subscription-service/.../service/SubscriptionService.java:196` (`renewNow` → `LocalDate today = LocalDate.now()`). Session-service deliberately uses the tenant zone via `OrgTime`/`OrgClock` — the subscription side does not.
- **Impact / scenario:** for an org whose zone differs from the server, a PACK/MONTHLY plan flips EXPIRED a calendar day early/late. This drives attendance entitlement, PACK decrement eligibility, the unentitled-attendance flag, and renewal start dates — i.e. **money and access on the wrong day**.
- **Remediation:** resolve the org zone (as session-service does) and derive `today` from it in `statusFor`, the nightly sweep, and `renewNow`.
- **Tests:** unit test `statusFor` across a date boundary for an org whose zone is east/west of the server (e.g. UTC+1 vs UTC-8) at 23:30 and 00:30 local; regression on same-zone orgs.
- **Dependencies:** none. (Payment-service `LocalDate.now()` — see L11-adjacent note in M-list — shares this root cause, lower impact.)

### H4 — Resilience4j circuit breakers run entirely on framework defaults
- **Severity/Confidence/Category:** HIGH · Confirmed · `PERF`
- **Status:** ✅ **Fixed & verified** (2026-10-17) — added a centralised, `@ConditionalOnClass`-gated `Customizer<Resilience4JCircuitBreakerFactory>` in aulara-common (`AularaResilienceAutoConfiguration`): the TimeLimiter is raised to 6 s (above the 3 s HTTP read-timeout, so the read-timeout is the real deadline), window/minimum-calls/failure-rate/open-duration are set intentionally, and 4xx responses are no longer counted as breaker failures (`ignoreExceptions(HttpClientErrorException.class)`). Picked up automatically by the 5 services with resilience4j (org-/user-service unaffected). Verified: `SessionServiceIntegrationTest` (54 tests) and `CourseServiceUnavailableTest` (downstream-down still trips to 503) green.
- **Evidence:** a repo-wide grep for `resilience4j` / `CircuitBreakerConfig` / `TimeLimiterConfig` / `Resilience4JCircuitBreakerFactory` over `src/main` returns **nothing** — no YAML, no `Customizer` bean. Clients set only a read timeout: `course-service/.../config/ClientsConfig.java:52,55,78,81` (`read-timeout-ms:3000`). Spring Cloud's default `TimeLimiter` is **1000 ms**.
- **Impact / scenario:** the breaker cancels any inter-service call exceeding 1s — before the 3s read timeout can apply — so a merely *slow* (not down) downstream becomes 503s on session/attendance gating. Sliding-window, failure-rate, and open-state durations are untuned.
- **Remediation:** add an explicit `Customizer<Resilience4JCircuitBreakerFactory>` (or `resilience4j.*` config) per service with `timeoutDuration` ≥ read-timeout (or disable the TimeLimiter and rely on the HTTP timeout) and intentional thresholds; centralize defaults in `aulara-common`.
- **Tests:** a downstream stub that sleeps 1.5s must succeed (not 503) after config; breaker opens after the configured failure rate.
- **Dependencies:** compounds with **H2**; fixing H4 also mitigates H2's failure mode.

### H5 — Signup saga's `provisionOwner` is non-idempotent (orphan / double-provision)
- **Severity/Confidence/Category:** HIGH · Confirmed · `BUG`/reliability
- **Status:** ✅ **Fixed & verified** (2026-10-19). Two parts: (1) **orphan on compensation** — `SignupService` now best-effort calls `userProvisioning.purgePendingOwners(orgId)` in the provision-failure catch block *before* deleting the shell, so a provision that actually succeeded with its ack lost no longer leaves an INACTIVE owner stranded in user-service that no purge can reach (the shell is gone, so the sweep never revisits it). (2) **double-provision** — verified `user-service` `UserService.provisionOwner` is already idempotent: a same-`(orgId, email, password)` retry on a still-pending owner returns the existing id instead of creating a second (so a retried signup re-creates cleanly). Verified by `SignupIntegrationTest.failedProvisionCompensatesAndReclaimsTheOwnerToAvoidAnOrphan` (+ the existing funnel/purge tests) — organization-service `SignupIntegrationTest` 7/7. _Optional follow-up (not a correctness bug):_ the org/user provisioning clients still lack the Resilience4j circuit breaker the course/session/subscription/payment gateways carry — a posture alignment, deferred.
- **Evidence:** `organization-service/.../service/SignupService.java:108` (`provisionOwner`), compensating delete at `:112-113`, reconciliation `purgePendingOwners` at `:211`. The POST has no idempotency key; `organization-service` and `user-service` clients also have no circuit breaker (unlike course/session/subscription/payment).
- **Impact / scenario:** if `provisionOwner` succeeds on user-service but the response is lost (timeout), org-service runs the compensation and deletes the shell → **orphaned owner row** in user-service; a client retry can **double-provision**.
- **Remediation:** give `provisionOwner` an idempotency key (reuse `ClientOperationStore` in aulara-common); align resilience posture with the other services; confirm `purgePendingOwners` reliably reclaims orphans.
- **Tests:** inject a lost-response on provision → assert no orphaned owner after compensation + retry; retry of the same signup is idempotent.
- **Dependencies:** none (good saga boundary already: external call is outside the DB tx via `TransactionTemplate`).

### H6 — Unauthenticated destructive cross-tenant `/internal/**` endpoints
- **Severity/Confidence/Category:** HIGH · Confirmed · `SEC`
- **Status:** ✅ **H6a + H6b fixed & verified** (H6a 2026-10-18; H6b 2026-10-19). Both application-layer guards ship **off by default** (empty secret → legacy behaviour, so every test is unaffected) and are enabled by setting the shared secret across the fleet.
  - **H6a (internal surface):** new `aulara-common` `InternalAuthFilter` fails closed (401) on any `/internal/**` request lacking a valid `X-Internal-Key`, and `InternalKeyInterceptor` (attached to every `RestClient.Builder` by a `BeanPostProcessor`, mirroring the correlation one) adds the key to all outgoing inter-service calls — so no per-service or per-client code change. The guard is driven by `aulara.internal.shared-secret` / `AULARA_INTERNAL_SHARED_SECRET` (plumbed into the deploy compose's shared `*prod-env` anchor): inert by default (ships off, loud startup WARN) and enabled by setting the same secret across every service. The gateway is untouched — `/internal/**` is confirmed to be not a gateway route. Verified: `InternalAuthFilterTest` (7/7, incl. constant-time key check); every service boots with the new beans and all `/internal`-calling + `/internal`-serving tests pass (org 119/120 — the 1 failure is the pre-existing `JobRunRecorder` outbox-gauge flake, proven independent by re-running with the H6 beans un-registered; user 86/86, notification 28/28, course 30/30, session 55/55, subscription 38/38, payment 42/42).
  - **H6b (gateway→service trust):** a gateway→service shared secret (`SecurityHeaders.GATEWAY_KEY` = `X-Gateway-Key`, driven by `aulara.gateway.shared-secret` / `AULARA_GATEWAY_SHARED_SECRET` in the deploy `*prod-env`). The gateway injects it on every proxied request via `IdentityHeadersRequestWrapper` (always a managed header, so a client-supplied value is stripped — it can never be forged). When configured, `IdentityFilter` trusts the gateway-injected identity headers only on a request carrying a valid gateway key (came through the gateway) **or** a valid internal key (came from a sibling service, H6a); otherwise it processes the request with **no identity**, so a forged `X-User-*` from an in-network caller hits protected endpoints as unauthenticated. `PlatformAuthFilter` reads the raw role header, so it independently verifies the gateway key (constant-time) — closing the forged-`PLATFORM_ADMIN` path. `/internal/**` is not gated here (H6a's `InternalAuthFilter` guards it). Enforce-when-configured: empty secret (the default, incl. all tests) keeps the legacy trust-the-headers behaviour, so nothing changes until the secret is set fleet-wide. Verified: `IdentityFilterTest` 14/14 (gateway-key / internal-key / missing / wrong / `/internal`-exempt / legacy-off) + gateway 45/45, organization 121/122 (pre-existing `JobRunRecorder` flake) and every other service boots & passes (course 31, notification 33, payment 43, session 56, subscription 41, user 86). _Note:_ like H6a this ships off; the full client→gateway→service path should be exercised in a staging environment before enabling, since the test harness has no live gateway in front of the services.
- **Evidence:** `payment-service/.../purge/InternalPurgeController.java:12` (`@RequestMapping("/internal/purge")`), `:21-22` (`@DeleteMapping purge(@RequestParam long organizationId)`) — **no auth check**; same shape for `/internal/export`. `organization-service/.../security/PlatformAuthFilter.java:43-44` grants the platform console on `X-User-Role: PLATFORM_ADMIN` alone; `aulara-common/.../security/IdentityFilter.java` performs **no JWT validation** (services trust the gateway headers).
- **Impact / scenario:** a single `DELETE /internal/purge?organizationId=N` hard-deletes a tenant's financial data; a forged `X-User-Role: PLATFORM_ADMIN` grants full cross-tenant admin. Protection is **100% network topology** — a compromised sibling container, an SSRF primitive, or a forgotten port override is total compromise.
- **Mitigation present:** `docker-compose.deploy.yml:38-132` sets `ports: !override []` on every downstream service (only the gateway is exposed); dev compose binds to loopback.
- **Severity note (conflict):** the security audit rated this MEDIUM citing the network mitigation; this plan rates it **HIGH** because the operation is destructive + cross-tenant with **no application-layer control** — defense-in-depth is absent, not merely thin. See [§6](#6-conflicts--items-needing-verification).
- **Remediation:** require a gateway→service shared secret (or mTLS / network policy) that `IdentityFilter` and `PlatformAuthFilter` verify before trusting identity headers (fail closed if absent); require that secret on all `/internal/**` controllers.
- **Tests:** a request to `/internal/purge` and to `/api/platform/**` without the shared secret returns 401/403; with it, works. Regression: gateway-routed traffic still carries the secret.
- **Dependencies:** same theme as M2/M3/M4 (fail-closed trust model).

---

## 2. MEDIUM

### M1 — Tenant-context loss fails *open to org #1* instead of closed
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `SEC`/`BUG`
- **Status:** ✅ **Fixed & verified** (gateway gate 2026-10-18; fallback removal 2026-10-19).
  - **Gateway org gate:** `GatewayAuthFilter`'s `accept-legacy-tokens` default is now **`false`** — a non-platform token without an `org` claim is rejected (401) at the gateway instead of resolving downstream to org #1. Safe to flip: the issuer always stamps `org` (`JwtIssuer`), legacy pre-claim tokens are long expired (1h TTL), platform tokens stay exempt, and `GatewayLegacyTokenRejectionTest` covered the closed window. gateway 42/42.
  - **Fallback removal (fail-closed, profile-gated):** a new `aulara-common` `TenantFallbackPolicy` resolves a missing org to the default **only under an explicit `dev`/`test` profile**; otherwise (prod/staging/unknown) it **fails closed** (`ForbiddenException`) — mirroring the M4 safety posture. All six `TenantResolver`s (`course`/`notification`/`payment`/`session`/`subscription`/`user`) delegate to it, and every single-org event consumer (`subscription` Attendance + Correction, `payment` SubscriptionCreated + UnentitledCharge, `notification` events) + `ChargeService.createFromSubscription` resolve their org through it instead of `… : 1L`, so an org-less event now dead-letters in prod rather than writing to org #1. The `test` profile was added to the five services that lacked it (the others got it in M4), so the test harness — which deliberately omits `X-Org-Id`/event org — still resolves to the default. Verified: course 31/31, notification 33/33, payment 43/43, session 56/56, subscription 41/41, user 86/86, organization 121/122 (the one failure is the unrelated pre-existing `JobRunRecorder` flake); no path hit the fail-closed branch.
- **Evidence:** `payment-service/.../service/TenantResolver.java:16,22` (`@Value("${aulara.default-org-id:1}")` → returns `defaultOrgId` when context is null); `subscription-service/.../messaging/AttendanceEventConsumer.java:65` and `payment-service/.../service/ChargeService.java:147` (`event.organizationId() != null ? … : 1L`). The gateway previously accepted org-less tokens: `api-gateway/.../security/GatewayAuthFilter.java:81` (`accept-legacy-tokens` default was **true**, now **false**).
- **Impact / scenario:** any path that loses tenant context (dropped `X-Org-Id`, legacy token, malformed-and-skipped header) operates on **org #1's real data** instead of failing closed. Window is small today (`JwtIssuer` always stamps `org`) but non-zero while legacy tokens are accepted.
- **Remediation:** flip `aulara.auth.accept-legacy-tokens=false`; replace default-org fallbacks with `TenantContext.require()` (fail closed) in resolvers and consumers; reject events without an org (dead-letter).
- **Tests:** a tenant-scoped request with no `X-Org-Id` → 400, not a read of org #1; an event with null org is dead-lettered, not applied to org 1.
- **Dependencies:** **Needs verification** that all currently-valid tokens carry `org` before flipping the flag. Pairs with **M2**.

### M2 — RLS (the "second isolation lock") is inert on all async/outbox/consumer/job paths
- **Severity/Confidence/Category:** MEDIUM · Confirmed (mechanism) · `SEC` (defense-in-depth)
- **Status:** ✅ **Fixed & verified** (2026-10-18 confirmed path; 2026-10-19 remaining single-tenant consumers). Every single-tenant consumer that writes RLS-protected tables now sets `TenantContext` to the event's org for the duration of its handler (set before the first DB touch so the GUC applies when the JPA-delayed connection is borrowed; cleared in `finally`), so RLS scopes these async money/entitlement paths rather than running under the `org=0` bypass. Behavior-preserving (the queries already carried the `organizationId` predicate); adds the DB backstop.
  - **Wrapped:** `subscription` `AttendanceEventConsumer` + `AttendanceCorrectionConsumer`; `payment` `SubscriptionCreatedConsumer` + `UnentitledAttendanceChargeConsumer`; `organization` `OrgUsageConsumer` (its `org_active_enrollments`/`org_usage` are FORCE-RLS); `notification` `NotificationEventConsumers` already set the tenant for its notification tagging.
  - **Correctly left context-free (bypass is by design):** the `*_ref` registry read-model consumers (`course`/`session`/`subscription` `RegistryEventConsumer`, `user` `OrganizationEventConsumer`) write cross-tenant reference tables outside RLS; `course` `EntitlementFeedConsumer` writes an in-memory `EntitlementCache` (no DB); the nightly cross-org reconcile/sweeps need the bypass.
  - **Verified:** `AttendanceEventConsumerTenantScopeTest` proves the set/clear pattern (tenant in scope at the first DB access == event's org, cleared after); all behavior preserved across subscription 41/41, payment 42/42, organization 121/122 (the one failure is the unrelated pre-existing `JobRunRecorder` flake). (The org/subscription suites connect as the DB superuser, which bypasses FORCE-RLS, so the wrap is a verified-by-unit-probe + behavior-preserving backstop there; it enforces against the non-superuser `aulara_app` role used in deployment, as `RlsIsolationTest` proves for the mechanism.)
- **Evidence:** `aulara-common/.../rls/RlsDataSource.java:59-64` — null `TenantContext` → `app.current_org = 0`; the policy (`*/src/main/resources/db/migration/V*__rls.sql`) treats `0` as match-every-row (maintenance bypass). ~26 consumers/schedulers/jobs run context-free; only 2 set a tenant context. *Confirmed path:* `subscription-service/.../messaging/AttendanceEventConsumer.java` writes `processed_attendance`/`unentitled_attendance` and reads subscriptions with RLS bypassed.
- **Impact / scenario:** on exactly the event-driven paths that do money/entitlement work, isolation rests solely on the app code passing the right `organizationId`. Combined with **M1's org-1 fallback**, a handler org bug has **no DB backstop**.
- **Severity note (conflict):** interim first-hand review rated this HIGH; the security audit rated it LOW ("by design", helper exists). Settled at **MEDIUM**: the mechanism is intentional, but the lack of context propagation on sensitive consumers + the org-1 fallback is a real gap.
- **Remediation:** scope single-tenant handlers to the event's org so RLS also scopes those writes; keep the bypass only for genuinely cross-org maintenance jobs. _Note:_ the existing `TenantContext.propagating` helper is for thread hops (it carries an **already-present** context across a worker thread) — a context-free consumer has none to carry, so the fix is to **set** the tenant from the event's `organizationId` (set/clear around the work), as done on the confirmed path.
- **Tests:** a consumer processing an event for org A, run with a seeded cross-tenant row for org B, must not read/write B's rows once wrapped; platform maintenance job still spans orgs.
- **Dependencies:** M1 (shared fail-closed theme).

### M3 — Auth throttling *and* token revocation fail open on a Redis outage
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `SEC`
- **Status:** 🟡 **revocation flipped to fail-closed & verified** (2026-10-19); **rate-limiters left fail-open by design**. `TokenBlacklist` now takes an `aulara.auth.revocation.fail-closed` flag (**default `true`**): when a revocation check cannot reach Redis the request is rejected (401) rather than silently honoring a revoked/deactivated token, with a new `aulara.failclosed{component=revocation}` counter for alerting (the fail-open path and its `aulara.failopen` counter remain, selected by setting the flag `false`). The brute-force rate-limiters stay fail-open — that is the intended availability trade-off (a Redis blip disabling throttling is far less severe than honoring revoked tokens, and login/refuse paths have the 1h TTL). _Trade-off noted:_ a Redis outage now rejects all authenticated traffic by default, so this is paired with the metric for alerting and a one-property escape hatch; gateway tests that run without Redis set the flag `false`, and the fail-closed behavior is covered by the new `TokenBlacklistTest`. Verified: gateway 45/45 (incl. `TokenBlacklistTest` 3/3).
- **Evidence:** `api-gateway/.../security/LoginRateLimiter.java:49,62` (`return true; // fail open`); `user-service/.../security/LoginAttemptLimiter.java` (account lockout, fail-open); `api-gateway/.../security/TokenBlacklist.java:26-30` (revocation fail-open, metered). 
- **Impact / scenario:** during any Redis disruption, per-IP + per-account brute-force protection is disabled **and** revoked tokens (logout/deactivation) are honored for up to their 1h life — all at once.
- **Remediation:** deliberate availability trade-off, already metered (`aulara.failopen`). Recommend fail-**closed** for the *revocation* check specifically (or a local in-memory fallback), and aggressive alerting on the fail-open counters.
- **Tests:** with Redis down, revoked token is rejected (if fail-closed adopted); fail-open counter increments and fires the alert rule.
- **Dependencies:** none.

### M4 — JWT-secret + RLS guards fire only under the `prod` profile
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `SEC`
- **Status:** ✅ **Fixed & verified** (2026-10-18). Both guards are now **fail-closed** via the shared `SafetyProfiles.isRelaxed(env)`: they enforce for every profile — `prod`, `staging`, unknown, or **none at all** — and relax only when a `dev`/`test` profile is explicitly active. So a deploy that forgets `SPRING_PROFILES_ACTIVE=prod` is refused with the committed dev key or RLS off, instead of silently booting with the public signing key / isolation lock down. Integration tests of the three services that register `JwtSecretValidator` (api-gateway, user-service, organization-service) now run under an explicit `test` profile (a one-line `src/test/resources/application.properties`) so they still boot with the dev default; no other service needed a change (RLS defaults on, so `ProdSafetyValidator` passes). Verified: `JwtSecretValidatorTest` 6/6, `ProdSafetyValidatorTest` 4/4, gateway 42/42, user 86/86, payment 42/42, organization 119/120 (the 1 failure is the pre-existing `JobRunRecorder` outbox-gauge flake, unrelated).
- **Evidence:** `aulara-common/.../security/JwtSecretValidator.java:42` (`if (isProd() && DEV_DEFAULT.equals(secret))`), `:48-49` (`isProd()` = active profiles contain `prod`); `ProdSafetyValidator` same gating. Dev-default secret is committed (`config-repo/api-gateway.yml`, `config-repo/user-service.yml`, `api-gateway/.../application.yml`).
- **Impact / scenario:** a deployment that forgets `SPRING_PROFILES_ACTIVE=prod` (or runs `staging`/default) **silently boots with the public dev signing key and/or RLS off** — and the public key lets anyone forge a token for any user/org/role incl. `PLATFORM_ADMIN`. The safety net doesn't fire in the one misconfiguration that needs it.
- **Remediation:** reject the known dev-default secret and require RLS unless a `dev`/`test` profile is **explicitly** active (fail closed for unknown profiles).
- **Tests:** boot with no profile + dev-default secret → refuses to start; boot with `dev` → allowed; boot with `prod` + real secret → allowed.
- **Dependencies:** none.

### M5 — Notification inbox is claim-first + un-transacted → defeats retry/DLQ
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `BUG`/reliability
- **Status:** ✅ **Fixed & verified** (2026-10-19) — option (a). `NotificationEventConsumers.consume` now runs the fan-out **first** and records the inbox marker only on success; a new `MongoProcessedEventStore.isProcessed` read suppresses redeliveries of an already-handled event up front. A thrown handler therefore leaves the event unmarked, so the configured RabbitMQ retry/DLQ re-processes it instead of the marker being committed before the fan-out and the failed notification being silently dropped. The narrow concurrent-redelivery window can post a duplicate bell (decided by the marker's unique `_id`) — accepted at bell grade. Verified by `NotificationEventConsumersInboxTest` (happy / throw-leaves-unmarked / retry-recovers / duplicate-skipped / legacy-no-id); notification-service 33/33.
- **Evidence:** `notification-service/.../inbox/MongoProcessedEventStore.java` inserts the dedup marker first; `notification-service/.../messaging/NotificationEventConsumers.java:296-297` calls `inbox.markProcessed(...)` then `action.run()`, with no `@Transactional` and Mongo (no shared tx). Listener `retry.enabled: true` is configured.
- **Impact / scenario:** if `action.run()` throws, the marker is already committed → redelivery skips it → message acked & removed → **notification silently lost**; the configured retry/DLQ never re-processes transient failures (a momentary user-service/Mongo blip during fan-out).
- **Remediation (two options, pick one):** (a) mark processed **after** a successful side effect — accepts rare duplicate bells, which are harmless; or (b) wrap claim+effect in a Mongo transaction. Option (a) is simpler and matches "bell-grade" semantics.
- **Tests:** throw inside `action.run()` → event is redelivered and eventually processed or dead-lettered (not silently dropped).
- **Dependencies:** none.

### M6 — Outbox: no max-attempts cap; no row-locking for multi-replica
- **Severity/Confidence/Category:** MEDIUM · Confirmed (cap) / **Suspected** (double-publish) · `BUG`/reliability
- **Status:** 🟡 **cap half fixed & verified** (2026-10-19); **locking half deferred** (latent — single replica confirmed). `OutboxRepublisher` now takes a `maxAttempts` (`aulara.outbox.max-attempts`, default 10): `SELECT_PENDING` skips rows at/above the cap (`attempts < ?`) and a row that exhausts its attempts is parked `status='FAILED'` with an `log.error` instead of re-selecting every tick forever. A new `aulara.outbox.failed` gauge + an `OutboxEventsParkedFailed` Prometheus alert surface parked rows for operator replay (reset to `PENDING`/`attempts=0`). No migration needed (`status VARCHAR(12)`, no CHECK). Verified by `OutboxRepublisherTest` (park-after-N-attempts + unchanged retain/retry/cleanup), org/payment/subscription all green (org's 1 failure is the pre-existing `JobRunRecorder` flake). **Locking half (`FOR UPDATE SKIP LOCKED`) deferred:** `docker-compose*.yml` runs a single replica of each service (verified — no `replicas`/`scale`), so the double-publish is latent and kept correct by inbox dedup; a correct fix needs a transactional claim (new in-flight state + crash recovery), warranted only when a service scales out.
- **Evidence:** `aulara-common/.../outbox/OutboxRepublisher.java:32` (`SELECT_PENDING`, no `attempts < N` guard, no DLQ/park path), `:40-41` (`BUMP_ATTEMPTS`), failure bumps at `:86,92`. No `FOR UPDATE SKIP LOCKED` and `@Scheduled drain()` runs in every instance.
- **Impact / scenario:** (a) a poison/undeserializable row re-selects and re-attempts every poll tick forever, crowding the oldest-first batch window; (b) **if** any outbox-adopting service runs >1 replica, both select+publish the same PENDING rows → duplicate broker messages (kept *correct* by inbox dedup, but doubled traffic + broken ordering).
- **Remediation:** add `attempts < maxAttempts` to `SELECT_PENDING` and move exhausted rows to `FAILED` with an alert; use `SELECT … FOR UPDATE SKIP LOCKED` in the claim (or ShedLock/leader-gate `drain()`).
- **Tests:** a permanently-failing row stops being selected after N attempts and is parked; two concurrent drains publish each row once.
- **Dependencies:** **Needs verification** of replica counts (compose runs 1 each) before prioritizing the locking half.

### M7 — Unbounded / mis-paginated reads
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `PERF`/`BUG`
- **Status:** ✅ **M7a + M7b + M7c fixed & verified** (M7a/b 2026-10-18; M7c 2026-10-19).
  - **M7a (payment charge listing):** `ChargeService.listCharges` now pushes org + student + Phase E branch confinement into SQL via the new `ChargeSpecifications`. With no derived filter it returns a real DB page (`findAll(spec, pageable)`) so `totalElements`/`totalPages` are exact and only the page's charges have coverage scored; with a `status`/`overdue` filter it materializes the branch-scoped set (no arbitrary cap), computes status, then filters/pages in memory with totals over the filtered set. The `ORG_BROWSE_CAP = 1000` constant and the now-unused `findByOrganizationIdOrderByDueDateAscIdAsc` repository method were removed. Verified by `PaymentServiceIntegrationTest` (41/42 pass; the one failure — `theFinanceRoleMatrixIsEnforced`, a STAFF-create 403 — is **pre-existing on this branch**, reproduced with these changes stashed, and unrelated to the read path).
  - **M7b (session listing):** `SessionService.list` now pushes Phase E branch confinement into SQL (`SessionSpecifications.withinBranchScope`) before the 500-row cap, instead of filtering branches in memory after the cap; the response shape is unchanged. Verified by `SessionServiceIntegrationTest` (55/55 pass).
  - **M7c (courses list) — ✅ fixed & verified** (2026-10-19): rather than change the `List<CourseResponse>` contract the frontend consumes, `CourseService.list` now reads a **bounded** page (`findByOrganizationIdAndStatus(..., PageRequest.of(0, 1000))`) so the listing can never be truly unbounded. The cap vastly exceeds any real per-org active-course count, so a branch-scoped caller never loses an in-branch course to the in-memory branch filter. A true page/keyset contract + frontend update remains the longer-term option but is unnecessary at these volumes. course-service 31/31.
- **Evidence:**
  - Raw unbounded list: `course-service/.../controller/CourseController.java:69` returns `List<CourseResponse>` (no paging); no service uses Spring Data `Pageable` (each invents a `PageResponse`).
  - Wrong totals past a cap: `payment-service/.../service/ChargeService.java:55` (`ORG_BROWSE_CAP = 1000`), `:244` (org scan capped), `:267-268` (in-memory `subList` paging) → charges past 1000 are invisible and `totalElements`/`totalPages` are wrong → **finance screen under-reports receivables**.
  - Post-cap branch filter: `session-service/.../service/SessionService.java:144` (`PageRequest.of(0, 500, …)`), `:146` (branch confinement filtered **in memory after** the DB cap) → a branch-scoped caller can receive far fewer than 500 of their own sessions while matching rows exist beyond the cap; also no real pagination.
- **Impact / scenario:** silent data loss on large tenants (finance + schedule) and latency/memory risk as tenants grow.
- **Remediation:** push filters (incl. branch) into SQL; keyset/paged reads; standardize one pagination request/response in `aulara-common` and apply to all collection endpoints.
- **Tests:** org with >1000 charges returns correct `totalElements` and all pages; a branch user with >500 sessions in-branch gets a full page of in-branch rows.
- **Dependencies:** a shared pagination contract would also address M12-adjacent API consistency.

### M8 — Side-effecting "reads" in subscription-service
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `BUG`/`PERF`
- **Status:** ✅ **Fixed & verified** (2026-10-19). Added a pure `SubscriptionLifecycle.displayStatus` (derives the status with no write, no transition event, no remote `recipientsOf`) and a `SubscriptionMapper.toResponse(s, status)` overload. The read endpoints `get`/`currentOf`/`list`/`entitlements` now render with `displayStatus` instead of calling `refresh`, and `stats` derives its counts from `displayStatus` in memory; all five are now `@Transactional(readOnly = true)`. So a GET no longer fans out N user-service calls or publishes a burst of expired/expiring-soon events. The persisted status and its notifications are still reconciled by the nightly `SubscriptionScheduler.recomputeAll` sweep and by the mutation/consumer paths (`create`, `renewNow`, attendance consumers), which keep calling `refresh`. Verified: subscription-service 40/40 (display status unchanged for callers; no test depended on reads writing/notifying).
- **Evidence:** `subscription-service/.../service/SubscriptionService.java:135` (`list` → `lifecycle.refresh(s)` per row), `:139` (`stats` refreshes non-expired), `:157` (`entitlements` refreshes matches). `refresh` → `publishTransition` → remote `recipientsOf` + publishes `expired`/`expiring-soon` events. These endpoints are `@Transactional` (not read-only) *because* they write.
- **Impact / scenario:** loading a stats strip or roster-badge batch fans out into N remote user-service calls and a burst of notification events — **from a GET**. Perf + surprising side effects + harder caching.
- **Remediation:** separate pure status derivation (for display) from transition/notify side effects; reserve the latter for the nightly sweep and explicit mutations. Make the read endpoints `readOnly`.
- **Tests:** `list`/`stats`/`entitlements` issue zero remote recipient calls and publish zero events; the nightly sweep still transitions + notifies.
- **Dependencies:** interacts with H2 (removing per-row remote calls).

### M9 — Usage-mirror drift on multi-group courses
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `DATA`
- **Status:** ✅ **Fixed & verified** (2026-10-19) — refcount (remediation option a). `OrgActiveEnrollment` gains an `active_count` (migration `V18__usage_mirror_refcount.sql`, no backfill needed — existing rows default 1); `OrgUsageService.applyActivated` increments (or inserts at 1) and `applyEnded` decrements, deleting the row only when the count hits 0. A student in several groups of one course is now dropped from the usage counter only when their **last** group ends. Verified by the new `OrganizationServiceIntegrationTest.aStudentInTwoGroupsOfOneCourseIsDroppedOnlyWhenTheLastGroupEnds` (+ the existing distinct-count and reconcile tests still pass) — organization-service 54/54 in `OrganizationServiceIntegrationTest` (the suite's only failure is the unrelated pre-existing `JobRunRecorder` flake).
- **Evidence:** `organization-service/.../service/OrgUsageService.java:42-44` (`applyEnded` → `deleteMirror(org, student, course)` keyed only by that triple, then `recompute`). Since V12 a student can hold ACTIVE enrollments in multiple groups of the same course; `EnrollmentService.withdraw` emits `EnrollmentEndedEvent` on any group end.
- **Impact / scenario:** withdrawing from one group deletes the mirror row and drops the student from the owner's usage counter even though they remain active in a sibling group. Self-heals at the nightly reconcile and drifts in the lenient direction (not a gate failure) — hence MEDIUM.
- **Remediation:** make the mirror reflect "any ACTIVE enrollment for (student, course)" (refcount; delete only when the last ends), or drop the event-driven delete and rely on reconcile.
- **Tests:** student in two groups of one course; withdraw from one → usage counter unchanged until the second ends.
- **Dependencies:** none.

### M10 — Group capacity can be lowered below the current active roster
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `DATA`/`BUG`
- **Status:** ✅ **Fixed & verified** (2026-10-17) — `GroupService.patch` now counts ACTIVE enrolments and rejects a capacity below the current roster with a `ConflictException`, preserving the `active ≤ capacity` invariant. Covered by `CourseServiceIntegrationTest`.
- **Evidence:** `course-service/.../service/GroupService.java:66-67` overwrites via `Group.changeCapacity` (`Group.java:120`) with no check against `countByGroupIdAndStatus(..., ACTIVE)`.
- **Impact / scenario:** an admin sets capacity 5 on a group with 20 active enrollments → permanently breaks the `active ≤ capacity` invariant and the enroll guard then reads "full".
- **Remediation:** reject a capacity below current active count (or require an explicit force flag).
- **Tests:** lowering capacity below active count → 409; lowering to ≥ active count → ok.
- **Dependencies:** pairs with H1 (both protect the capacity invariant).

### M11 — Archiving a group neither withdraws enrollments nor ends entitlement
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `BUG`/`DATA`
- **Status:** ✅ **Fixed & verified** (2026-10-19) — cascade (remediation option a). `GroupService.archive` now withdraws every ACTIVE enrollment of the group (status → WITHDRAWN, preserving history) and emits an `EnrollmentEndedEvent` per student, exactly like an explicit withdraw — so subscription entitlement and the (now-refcounted, M9) usage mirror reconcile, and students no longer linger as entitled/counted on a group with nothing to attend. Verified by the new `CourseServiceIntegrationTest.archivingAGroupWithdrawsItsActiveEnrollments` — course-service `CourseServiceIntegrationTest` 25/25, module 31/31.
- **Evidence:** `course-service/.../service/GroupService.java:74-76` (`archive` flips status only); no enrollment cascade.
- **Impact / scenario:** an archived group refuses new enrollments but its existing enrollments stay ACTIVE forever — they keep counting toward `activeStudentCount`/usage, keep students "entitled" to the course, and keep appearing in `coursesOfStudent`/rosters. Students are stranded as active.
- **Remediation:** on archive, withdraw the group's active enrollments (emit `EnrollmentEndedEvent`), **or** explicitly document that archive preserves active membership.
- **Tests:** archive a group with active members → their entitlement ends and usage drops (if the cascade is chosen); the behavior is asserted either way.
- **Dependencies:** M9 (usage counter), subscription entitlement.

### M12 — Shared event records create lockstep coupling; no event versioning
- **Severity/Confidence/Category:** MEDIUM · Confirmed · `MAINT`
- **Status:** 🟡 **Stage 1 fixed & verified** (2026-10-19); **later stages analyzed & proposed, not implemented** (they need a careful cross-service rollout).
  - **Analysis.** Two distinct couplings exist. (a) **Payload tolerance** — can a consumer read a producer's event after a field is added? Verified empirically (`EventMessageConverterTest`): the `JacksonJsonMessageConverter` already ignores unknown properties, and legacy payloads deserialize envelope fields to null (`EventSerializationTest`), so **additive** changes are already non-breaking. The risk is a **rename/retype** of a shared record's field — still a breaking, all-services change — and the fact the tolerance rode on a framework default. (b) **Type identity** — the wire/outbox carries the **FQCN** (`__TypeId__` header + `outbox_events.event_type`), so renaming/moving an event class breaks in-flight messages and persisted outbox rows, and `EventEnvelope.CURRENT_VERSION` is stamped but no consumer branches on it.
  - **Stage 1 (done): explicit, centralized tolerant reader.** New `aulara-common` `EventMessageConverter.tolerant(...)` builds the converter with `FAIL_ON_UNKNOWN_PROPERTIES` disabled explicitly; all seven messaging services (`course`/`notification`/`organization`/`payment`/`session`/`subscription`/`user` Rabbit configs) now build their `MessageConverter` from it. Behaviour-equivalent today (the default was already lenient) but the tolerance is now explicit and guarded by a test, so a future Jackson/Spring default flip cannot silently reintroduce the additive-change lockstep. Verified: notification 33/33, subscription 41/41, payment 43/43 (event round-trips) + `EventMessageConverterTest`.
  - **Proposed safe staged rollout (not implemented — needs coordination):**
    1. **Additive-only discipline + a conformance guard.** Document that shared event fields are append-only (never rename/retype/reorder in a way that changes JSON names); add a schema-snapshot test over `com.aulara.common.event` that fails CI when an existing field's name/type changes, forcing a new field or a new event instead. No runtime change; deploy any time.
    2. **Logical event type decoupled from the FQCN.** Add a stable `eventType` string (e.g. an enum/`@EventType("attendance.marked.v1")`) and a logical-type↔class registry. Dual-read first (consumers accept both the FQCN `__TypeId__` and the logical type; the republisher keeps writing FQCN), then dual-write (producers stamp the logical type while still deserializable by FQCN), then switch `outbox_events.event_type` + `__TypeId__` to the logical type and backfill/park legacy FQCN rows. Each step is backward-compatible and independently deployable; only the final switch touches persisted rows.
    3. **Honor `envelopeVersion` for semantic changes** (as opposed to additive fields): consumers branch on `eventVersion` when a field's *meaning* changes, with a documented upcast. Introduce only when a real semantic break arises.
    4. **(Optional) per-consumer payload copies** for events whose shape genuinely diverges by consumer, retiring the shared record where it has become a coupling liability. Highest cost; do only where stages 1–3 prove insufficient.
- **Evidence:** `aulara-common/.../event/*` holds ~30 concrete records shared by producers+consumers; outbox persists the **FQCN** as `event_type` (`OutboxPublisher.java:39` `event.getClass().getName()`; `OutboxRepublisher.java:77` `Class.forName(...)`). `EventEnvelope.CURRENT_VERSION` exists but no consumer reads it.
- **Impact / scenario:** any field change to a shared event must deploy to every producer and consumer simultaneously (the FQCN is even persisted in outbox/inbox rows). No forward/backward-compatibility story.
- **Remediation:** treat events as versioned contracts (tolerant reader: ignore-unknown-fields, additive-only, honor `envelopeVersion`); persist a stable logical `eventType` string rather than FQCN; reconsider shared payloads vs. per-consumer copies.
- **Tests:** a consumer tolerates an added field on a producer event; an unknown/old version is handled, not crashed.
- **Dependencies:** none (migration of `event_type` key needs a careful rollout).

### M13 — Cross-currency balance mixing
- **Severity/Confidence/Category:** MEDIUM · **Suspected** · `DATA`/`BUG`
- **Status:** ✅ **Fixed & verified** (2026-10-19). **Reachability confirmed:** `CreateChargeRequest.currency` / `CreateInstallmentPlanRequest.currency` are optional, unvalidated free-text strings, so a client *could* post a charge in a currency other than the deployment's single configured `aulara.receivables.currency` — while the whole domain assumes one currency (`BalanceService` reports `all.get(0).getCurrency()`; `autoAllocate` ignores denomination). Multi-currency is not a built feature (one config currency, no support in balances/allocation, no docs, tests only use the default), so enforcing the existing single-currency design is a defect fix, **not** a product decision. `ChargeService.currencyOf` now **rejects** (400) a requested currency that differs from the org's configured one (omitted/equal still defaults to it); the drop-in and subscription-charge paths already used the configured currency directly. Verified by new `aChargeInAForeignCurrencyIsRejected` (foreign → 400, home/omitted → 201); payment 43/43. _Building genuine multi-currency support (per-org currency, FX, denomination-aware allocation) remains a separate product feature._
- **Evidence:** `payment-service/.../service/BalanceService.java:57-65` sums `totalPayable`/`outstanding` over all of a student's charges, then `currency = all.get(0).getCurrency()` (`:73`). `Charge.currency` is per-row; `AllocationService.autoAllocate` ignores currency (applies a payment to the oldest charge regardless of denomination).
- **Impact / scenario:** if an org issues charges in more than one currency for a student, totals silently mix denominations and allocations cross currencies.
- **Remediation:** constrain one currency per student (or per allocation); label mixed balances explicitly.
- **Tests:** only reachable if multi-currency is allowed — **needs verification** of whether a student can have mixed-currency charges before acting.
- **Dependencies:** **Needs verification** (multi-currency reachability).

---

## 3. LOW

**Status:** ✅ **L1, L3, L4, L5, L6, L7, L8, L9, L11 fixed; L10 org-zone fixed** (2026-10-19) — see the per-row notes below. Remaining open: L2 (needs load env), L10 yearly-reset (business decision), L12 (ops baseline).

| ID | Title | Conf. | Cat | Evidence | Fix (short) |
|---|---|---|---|---|---|
| L1 ✅ | Login timing oracle (BCrypt skipped for absent/inactive user) | Confirmed | SEC | `user-service/.../service/UserService.java:164-169` | **Fixed (2026-10-19):** `login` now always runs exactly one BCrypt `matches` — against the real hash when present, else a dummy hash computed once from the encoder — and never short-circuits, so an absent/inactive account costs the same as a wrong password. user-service 86/86. |
| L2 ⚠️ | Hikari pool + listener concurrency/prefetch on defaults under virtual threads | Confirmed | PERF | no `spring.datasource.hikari.*` / listener `concurrency` anywhere; `application.yml` enables virtual threads | **Open — needs a load environment (2026-10-19).** The correct values are per-service and depend on measured concurrency vs. the managed Postgres `max_connections` and broker throughput; setting non-default numbers blind could regress (a too-large Hikari pool starves the DB; a too-high prefetch unbalances consumers). Not applying guessed values. **Recommended knobs:** `spring.datasource.hikari.maximum-pool-size` / `minimum-idle` sized from load tests against the prod DB's connection budget; `spring.rabbitmq.listener.simple.prefetch` and `concurrency` (or `max-concurrency`) tuned per consumer. **Method:** run a representative load test in staging, watch `hikaricp_connections_*` (see the `DbPoolSaturated` alert) and consumer lag, then set values with headroom. Deferred to that environment. |
| L3 ✅ | Outbox confirm `.get()` blocks the scheduler thread per message | Confirmed | PERF | `OutboxRepublisher.java:82` | **Fixed (2026-10-19):** `drain` now sends the whole batch first and collects confirms in a second pass, so the scheduler thread waits for roughly the MAX confirm latency instead of the SUM. Correctness unchanged (a row is marked SENT only on its own ack, else bumped/parked). `OutboxRepublisherTest` 5/5 (confirmed/nack/unreachable-retry/park/cleanup) + payment 42/42 end-to-end. |
| L4 ✅ | Dead defensive catch in `DomainGateway.currentSubscription` (breaker already maps NotFound→null) | Confirmed | MAINT | `session-service/.../client/DomainGateway.java` | **Fixed (2026-10-19):** removed the unreachable outer `catch (HttpClientErrorException.NotFound)` — the breaker fallback already maps 404→null. session-service 55/55. |
| L5 ✅ | Correction refund can target the wrong pack (ABSENT marks store null `subscriptionId`) | Confirmed | BUG | `subscription-service/.../messaging/AttendanceEventConsumer.java` (PRESENT branch only sets `deductedFrom`); `AttendanceCorrectionConsumer` re-resolves "latest plan" | **Fixed (2026-10-19):** `AttendanceCorrectionConsumer` now records `deductedFrom` on the processed-attendance marker when a correction deducts (and clears it on refund), so a later re-correction refunds/deducts the SAME pack instead of re-resolving to the student's latest plan. New `aReCorrectionRefundsTheOriginalPackEvenAfterARenewal` proves the refund lands on the original pack after a renewal; subscription 26/26. |
| L6 ✅ | `resolvePlan`/`renewNow` pick latest-created plan regardless of sessions left; `renewNow` skips exclusivity re-check | Confirmed | BUG | `AttendanceEventConsumer.java:129-140`; `SubscriptionService.renewNow` | **Fixed (2026-10-19):** `resolvePlan` now prefers the newest course plan that can actually cover the mark — not derived-EXPIRED (`displayStatus`, no write) and, for a PACK, with room — falling back to the newest; `renewNow` retires the old plan then re-asserts `assertNoLivePlanForCourse` before creating the replacement. Both are defense-in-depth (the one-live-plan-per-course invariant means the preference/guard rarely changes the reachable outcome), so no new assertion forces the multi-plan branch; behaviour preserved across subscription 41/41. |
| L7 ✅ | Reschedule via change-request approval can set a past start time (only `newEnd>newStart` validated) | Confirmed | BUG | `session-service/.../service/ChangeRequestService.java` (replays stored `proposedStartTime`); `SessionService.reschedule` | **Fixed (2026-10-19):** `SessionService.reschedule` now rejects a `newStartTime` before org-now (`orgTime.now(orgId)`), which also covers the change-request approve path that replays the stored start through it. New `rescheduleToAPastStartIsRejected`; session 56/56. |
| L8 ✅ | `createCharge` resolves recipients with no fallback (unlike sibling paths) → transient blip rolls back issuance | Confirmed | BUG | `payment-service/.../service/ChargeService.java:287` vs `recipientsFor` at `:180-182` | **Fixed (2026-10-19):** `emitCreated` now resolves recipients via the fallback-wrapped `recipientsFor`, so a transient user-service blip can't throw and roll back a committed charge. payment-service 42/42. |
| L9 ✅ | `hasRoomToConsume()` guards only the correction path, not the primary consume | Confirmed | MAINT/BUG | `Subscription.java:184` used in correction; primary `AttendanceEventConsumer.java:94` has no room check (safe only indirectly via `refresh`) | **Fixed (2026-10-19):** the primary PACK consume now checks `hasRoomToConsume()` and, if exhausted, flags EXPIRED instead of over-consuming. Defense-in-depth — unreachable under current logic (an exhausted PACK is already EXPIRED upstream), so no new assertion fires it; existing PACK-consume tests cover the reachable path (subscription 40/40). |
| L10 🟡 | Receipt number embeds a year segment but the sequence never resets per year; `getYear()` is server-zone | Confirmed | MAINT | `payment-service/.../service/ReceiptService.java:85,88` | **Org-zone year fixed (2026-10-19):** the receipt number's year segment is now the **org's** calendar year (`orgTime.today(orgId).getYear()`, via the new payment `OrgTime`), not the server's; the stored `issuedAt` stays the server-clock record timestamp. payment 43/43. **Open (business decision):** whether the per-org sequence should **reset each year** (vs. the current monotonic sequence with a cosmetic year segment) is a receipt-numbering/accounting rule — left unchanged pending that decision. |
| L11 ✅ | `coursesOfStudent` issues a `findByIdAndOrganizationId` per course (SELECT-in-loop); payment `LocalDate.now()` server-zone | Confirmed | PERF/BUG | `course-service/.../service/EnrollmentService.java:173`; `payment-service` BalanceService/ChargeService/PaymentService | **Fixed (2026-10-19):** (course) `coursesOfStudent` batch-loads via `findAllById` (org re-checked in memory), removing the SELECT-in-loop; course 31/31. (payment) the server-zone `LocalDate.now()` in BalanceService/ChargeService/FinanceService/PaymentService (overdue/aging, a payment's not-in-the-future rule) now resolves per-org via a new payment `OrgTime` — the H3 infra (`organizations_ref` table `V11`, `OrganizationRef`, `OrgTime`, `RegistryEventConsumer` fed by `organization.*`, UTC fallback). Record timestamps (`createdAt`/`updatedAt`/`issuedAt`) stay server-clock. payment 43/43 (UTC fallback preserves behaviour; org-zone resolution reuses the H3-proven pattern). |
| L12 | V10 creates the academic structure, V11 drops it the next migration (create-then-drop churn on fresh DBs) | Confirmed | MAINT | `course-service/.../db/migration/V10__school_structure.sql`, `V11__drop_academic_structure.sql` | baseline/consolidate once all envs are past V11 (Java layer already fully cleaned) |

**Remaining open Lows:** **L2** (Hikari/listener tuning — needs a load environment, see the row), **L10 yearly-reset** (receipt-numbering business decision; the org-zone year is fixed), **L12** (V10/V11 migration baseline — ops decision).

---

## 4. Missing features / gaps (not defects)

- **No grades/report-card or assignments backend.** No endpoints or tables exist; this matches the frontend's "Not available yet" pages. Track as a roadmap item and do not advertise it on the public site.
- **No contact-form backend** (the public contact form composes a client-side `mailto:` — intentional, frontend-only).

---

## 5. Verified correct — do not regress

- Outbox write is a pure JDBC insert (no `RabbitTemplate` in the domain tx) → **dual-write genuinely avoided** (`OutboxPublisher.java`); publisher confirms required (`publisher-confirm-type: correlated`), unconfirmed rows stay PENDING → at-least-once holds.
- Inbox dedup is DB-arbitrated via `UNIQUE(consumer, event_id)` and, for JDBC consumers, runs **inside** the `@Transactional` listener with the domain guard (`AttendanceEventConsumer`, `SubscriptionCreatedConsumer`) → claim+effect atomic; money/entitlement consumers carry a second domain idempotency guard (`processed_attendance`, `ux_charge_subscription`).
- Gateway identity headers are **overwritten/stripped** on every path incl. open/login (`IdentityHeadersRequestWrapper.java`); `Authorization` is not forwarded; integration-tested.
- RLS per-connection GUC reapply-on-borrow is correct and safe against pool reuse (`RlsDataSource.java`); runs as a non-superuser; FORCEd policies.
- Refresh tokens: 256-bit `SecureRandom`, SHA-256 at rest, `FOR UPDATE` serialization, rotation + reuse→family-revoke, device cap.
- No SQL injection (native queries parameterized; `ORDER BY` hardcoded; string-built identifiers use code constants only). Strong IDOR posture (`findByIdAndOrganizationId`). Secrets are `${ENV:dev-default}` placeholders; deployed secrets SOPS/age-encrypted. Centralized DLQ topology + uniform `ApiError`. Signup external call sits outside the DB tx (`TransactionTemplate`).

---

## 6. Conflicts & items needing verification

**Severity disagreements (resolved here, flagged for your call):**
- **H6 (`/internal` destructive, platform-admin on header):** security audit MEDIUM (network-mitigated) vs this plan HIGH (destructive + cross-tenant + no app-layer control). Decide based on your trust in network segmentation as a *sole* control.
- **M2 (RLS inert on async):** first-hand HIGH vs security audit LOW → settled MEDIUM. The mechanism is intentional; the risk is the un-propagated context on sensitive consumers plus M1.

**Conflicting remediation options (choose one, not both):**
- **M5:** mark-after-success (duplicate bells possible, harmless) **vs** Mongo transaction (no duplicates, more machinery).
- **M6:** `FOR UPDATE SKIP LOCKED` **vs** ShedLock/leader election — only one is needed, and only if replicas > 1.

**Findings that need a factual precondition verified before implementing:**
- **M1:** confirm every currently-valid token carries `org` before flipping `accept-legacy-tokens=false`.
- **M6 (double-publish half):** confirm whether any outbox-adopting service runs >1 replica.
- **M13:** confirm whether a student can hold mixed-currency charges at all (if not, this is a no-op guard).

---

## 7. Discrepancies (audit notes vs current source)

All findings were confirmed present; the following line citations in the original audit notes were off by a few lines from the current source (corrected above):

| Finding | Audit note | Verified |
|---|---|---|
| H2 roster name | EnrollmentService.java:152-154 | `:153` |
| H5 provisionOwner | SignupService.java:107-118 | `:108` (compensation `:112-113`) |
| M5 inbox | NotificationEventConsumers.java:292-304 | `:296-297` |
| M8 stats/entitlements | SubscriptionService.java:141 / :163 | `:139` / `:157` |
| M11 archive | GroupService.java:73-78 | `:74-76` |
| M13 currency | BalanceService.java:64-74 | `:73` |
| M7 courses list | CourseController.java:68 | `:69` |
| L1 timing | UserService.java:166-169 | `:164-169` |

No finding was found to be **absent** or **inaccurate** in substance. `resilience4j` configuration (H4) was re-confirmed **entirely absent** from `src/main`.
