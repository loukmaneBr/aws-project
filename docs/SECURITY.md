# Security gate (BUILD_PLAN_V3 Phase 29)

Quality Gate #2 — the pre-production hardening consolidation. Landed across three PRs (see the sign-off at
the end of this document):

- **PR-A** — CI security scan gates, coarse write-rate limits, and the consolidated
  failure-mode pack as a required CI job.
- **PR-B** — PostgreSQL Row-Level Security as the second, independent isolation lock (app-layer proven
  since Phase 10; RLS is defense-in-depth), with the independence proof and connection-leak test.
- **PR-C** — JWT `kid` + dual-accept rotation mechanism, the internal-trust posture statement, and the
  penetration-checklist report + findings triage / sign-off.

## CI scan gates (PR-A)

Two required checks on every push + PR to `main` (`.github/workflows/security.yml`):

- **Dependency & vulnerability scan** (Trivy fs) — fails on a **fixable CRITICAL** dependency
  vulnerability. HIGH-severity triage + any accepted findings are the owner's sign-off step; tighten
  `severity` to `CRITICAL,HIGH` once recorded.
- **Secret scan** (gitleaks) — fails on a leaked secret. `.gitleaks.toml` allowlists the documented
  dev-only defaults and placeholders (real deployed secrets are SOPS-encrypted, never plaintext here).
- **Image scan** (Trivy, in `release.yml`) — a tag build now **fails on fixable CRITICAL/HIGH** image
  vulnerabilities (Phase 28 was report-only).

## Coarse write-rate limits (PR-A)

The gateway applies a **per-user-per-org** abuse ceiling to authenticated **mutation** requests
(`POST`/`PUT`/`PATCH`/`DELETE` on `/api/**`) — Redis-backed, fail-open, generous enough that a busy
front desk never reaches it but a scripted flood does (`aulara.auth.write-rate-limit`, default 300 / 60 s).

**Error contract (429 family):** an exceeded limit returns **HTTP 429** with the standard `ApiError`
envelope (`status`, `message`, `path`, `timestamp`). Reads are never throttled; the open surfaces
(login / refresh / signup / password-recovery) keep their own tighter per-IP limits. Proven by
`GatewayWriteRateLimitTest` on a real Redis (over-budget write → 429, reads unaffected).

## Failure-mode pack (PR-A)

The resilience directive's standing proof, consolidated as a **required CI job** (`Failure-mode pack`,
`-Dgroups=failure-mode`). Currently covers:

| Mode | Test |
|---|---|
| broker unreachable → retain-and-retry (lossless) | `OutboxRepublisherTest` |
| duplicate request → idempotent (first outcome wins) | `JdbcClientOperationStoreTest` |
| dependency (user-service) down → fail-fast 503 | `CourseServiceUnavailableTest` |
| provider outage → retry → DLQ without blocking the bell | `EmailDispatchIntegrationTest#aProviderOutageRetriesThenParksToDlqWithoutBlockingTheBell` |

The remaining directed modes (Redis-kill fail-open, duplicate-delivery inbox dedup, two-writer
optimistic lock) are exercised by the main suite and folded into this pack incrementally by adding the
`@Tag("failure-mode")` marker — the job is the permanent home for the resilience proofs.

## Row-Level Security — the second isolation lock (PR-B)

Tenant isolation has been enforced at the **app layer** since Phase 10 (org-scoped finders + the
`TenantContext` set from `X-Org-Id`, proven by the tenant-isolation pack). RLS adds a **second,
independent lock inside PostgreSQL** so that a single forgotten `WHERE organization_id = ?` in a
repository method cannot leak another tenant's rows — the database itself refuses.

### How it works

- **Per-connection scope.** The kernel `RlsDataSource` (a `DelegatingDataSource` installed by
  `AularaRlsAutoConfiguration` on every relational service) sets the session GUC `app.current_org` on
  **every** connection borrow, from the current `TenantContext`. Because it is reapplied on each borrow,
  a pooled connection can never carry one request's scope into the next — proven by the
  connection-leak test under concurrency (240 alternating-org borrows, zero leak).
- **FORCEd per-table policy.** Each tenant table has `ENABLE` + **`FORCE ROW LEVEL SECURITY`** (so even
  the table owner is subject) and one policy scoping both reads (`USING`) and writes (`WITH CHECK`) to
  `app.current_org`.
- **The toggle lives in `app.current_org`, not PostgreSQL's `row_security` switch.** On a FORCEd table,
  `SET row_security = off` *raises an error* for a non-superuser instead of bypassing, so it cannot serve
  as the maintenance bypass. Instead the GUC carries three states:
  | `app.current_org` | Who sets it | Effect |
  |---|---|---|
  | a real org id | a tenant request (`TenantContext` populated) | that org's rows only |
  | `0` (sentinel — never a real org) | a trusted no-tenant borrow: platform token, scheduled job, event consumer, Flyway, and the **entire flag-off state** | every row (maintenance bypass) |
  | unset | a raw connection that skipped the kernel | **no** row (fail-closed) |

### ⚠️ Operational requirement: the app role must be NON-SUPERUSER

A PostgreSQL **superuser bypasses RLS unconditionally** — `FORCE` does not apply to it. If the app
connects as a superuser, these policies silently do nothing. Therefore:

- **Managed Postgres (staging/prod):** the application database role **must not** be a superuser (and
  must not have `BYPASSRLS`). It owns its service's tables (so migrations and `FORCE` apply) but carries
  no bypass attribute. This is the default for a provisioned app role on most managed providers — **verify
  it** before enabling the flag (`\du` → the role has *no* "Superuser"/"Bypass RLS" attribute).
- The isolation proof enforces this in-test: `RlsIsolationTest` creates a non-superuser owner role
  (`aulara_app`) via a container init script and connects as it, because the Testcontainers default user
  *is* a superuser and would mask a broken policy.

### Rollout & rollback

Runtime enforcement is gated by **`aulara.rls.enabled`** (default **false**). The FORCEd policies ship
inert: with the flag off the kernel sets the `0` sentinel on every borrow, so the app-layer filter stays
the primary (and only active) lock and behavior is unchanged. Enable per-service by flipping the flag —
**rollback is flipping it back**, never a down-migration. Recommended order: enable in staging, run the
tenant-isolation pack, then enable in prod one service at a time.

### What is protected

The **tenant domain tables** per service — the rows an app-layer org-scoped finder reads as tenant
business data:

| Service | Row-secured tables |
|---|---|
| course | `courses`, `enrollments` |
| user | `users`, `student_profiles`, `teacher_profiles`, `parent_student_links` |
| session | `sessions`, `attendance_records`, `session_change_requests`, `attendance_corrections`, `rooms`, `org_holidays`, `schedule_templates`, `generation_ledger` |
| payment | `payments`, `charges`, `installment_plans`, `payment_allocations`, `receipts` |
| subscription | `subscriptions`, `renewal_requests` |
| organization | `branches`, `saas_subscriptions`, `invoices`, `org_active_enrollments`, `org_usage` |

**Deliberately excluded:** the cross-tenant `organizations` registry (ADR-004 — keyed by its own id, the
one cross-tenant surface) and the global `saas_plans`/`plan_bands` catalog (no tenant column, must stay
readable to all); the outbox, consumer-inbox/dedup, `client_operations`, `audit_log` and `job_runs` infra
tables; and the registry read-models (`*_ref`) — all written/read by trusted, **context-free** paths that
land on the `0` sentinel by construction, so RLS on them would add risk without adding isolation.

### Trust boundary (accepted)

A no-tenant borrow is trusted and sees all orgs (the `0` sentinel). The kernel cannot distinguish a
legitimate platform/job/consumer borrow from a tenant request that *lost* its `TenantContext`, so a
missing-context bug on a tenant path is **fail-open at the RLS layer** — but such a request would already
have failed authentication/authorization at the app layer, which remains the primary lock. RLS's job here
is to catch the **query-scoping** bug class (a repository read/write missing its org predicate while still
running under a tenant context), which it catches completely — proven by `RlsIsolationTest` on
course-service and payment-service (money), where the app filter is deliberately sabotaged (no
`WHERE organization_id`) yet each tenant still sees only its own rows and a cross-org write is rejected by
`WITH CHECK`.

## JWT signing-key rotation (PR-C)

Access tokens are HS256, signed by the issuers (user-service for tenant tokens, organization-service for
platform-admin tokens) and validated **only** at the gateway. Rotating the shared signing secret used to
mean a flag day — every live token invalidated at once. Now rotation is **dual-accept**, keyed by a `kid`
(key id) in the JWT header:

- Each issued token carries `kid` = `aulara.security.jwt.active-kid`.
- The gateway holds a small keyset — the **active** key (`secret`/`active-kid`) and, during a rotation
  window only, the **retiring** key (`previous-secret`/`previous-kid`). A token's `kid` selects which key
  verifies it, so tokens signed by *either* are accepted.
- A token with an **unknown** `kid` is rejected. A token with **no** `kid` (issued before this change;
  access tokens live ≤ 1 h) falls back to the active key for backward compatibility.

**Rotation runbook** (zero forced re-login):

1. Generate the new secret. Set it as `JWT_SECRET`, move the old value to `JWT_PREVIOUS_SECRET`, bump
   `JWT_ACTIVE_KID` (e.g. `v1`→`v2`) and set `JWT_PREVIOUS_KID` to the old id. Deploy the **gateway**
   first — it now accepts both keys.
2. Deploy the **issuers** — they now sign with the new key/`kid`.
3. Wait one max-token-lifetime (access 1 h; platform-admin `PLATFORM_JWT_EXPIRY_HOURS`, default 24 h) so
   every token signed by the old key has expired.
4. Clear `JWT_PREVIOUS_SECRET`/`JWT_PREVIOUS_KID` and redeploy the gateway. The old key is now refused.

Because every key in the set is an HMAC secret, `kid` only selects *which* secret verifies — it is not a
trust boundary and enables no algorithm-confusion or downgrade (jjwt rejects `alg:none` and enforces the
MAC algorithm against the located key). Proven by `JwtServiceTest`: active-key and retiring-key tokens
both parse during a window, an unknown `kid` is rejected, and once the window closes the retired key is
refused.

## Internal-trust posture (PR-C)

**The gateway is the single authentication boundary.** Every `/api/**` request is validated there
(`GatewayAuthFilter`): the Bearer JWT is verified, revocation is checked (`jti` blacklist + per-user
block), platform and tenant surfaces are kept apart, and then the gateway **strips any client-supplied
identity headers and injects trusted ones** derived from the verified claims —
`X-User-Id`, `X-Org-Id`, `X-User-Role`, `X-Jti` (`IdentityHeadersRequestWrapper`). A client cannot forge
`X-Org-Id`: whatever it sends is discarded and replaced.

**Downstream services trust those injected headers** (they run no JWT validation of their own — see
`TenantContext`/`IdentityFilter`, populated from `X-Org-Id`). That trust is sound **only while the
services are not directly reachable** — the security of the whole system rests on the network topology:

- **Deployment invariant:** only the gateway (and the public open surfaces it fronts) is published.
  user/course/session/payment/subscription/organization/notification, plus Postgres/Mongo/Redis/RabbitMQ,
  sit on an **internal-only network** with no host port binding (Phase 28 `docker-compose.deploy.yml`
  drops the local port mappings; the single-VM firewall exposes only 443→gateway). A request that reached
  a service directly would carry no gateway validation — so it **must not be able to**.
- **Residual risk (accepted, documented):** this is a *trusted-internal-network* model appropriate for the
  boring single-VM topology (ADR-010). It has no service-to-service authentication: a foothold on the
  internal network could call a service with a forged `X-Org-Id`. If services are ever split across hosts
  or exposed, this posture must be upgraded to mTLS or signed internal calls before that happens. RLS
  (PR-B) is the one lock that still bites even then — a forged `X-Org-Id` only scopes the caller to *that*
  org's rows, not everyone's.

## Penetration self-assessment checklist (PR-C)

A pre-production review of the threat surface. **Verified** = enforced in code with a test; **Operator**
= a control the deploying operator owns (this repo cannot prove it). An external penetration test itself
is an operator/vendor engagement — this checklist is the internal baseline to hand them, not a substitute.

| # | Threat | Control | Status |
|---|---|---|---|
| 1 | Forged / tampered token | HS256 verify at the gateway; `alg:none` refused | Verified — `JwtServiceTest`, `GatewayAuthIntegrationTest` |
| 2 | Stolen token replay after logout | `jti` blacklist + per-user block | Verified — `GatewayRevocationIntegrationTest` |
| 3 | Long-lived stolen token | 1 h access TTL + rotating refresh w/ reuse detection | Verified — Phase 14 auth suite |
| 4 | Signing-key compromise | dual-accept `kid` rotation (runbook above) | Verified — `JwtServiceTest` |
| 5 | Cross-tenant read/write (app bug) | app-layer org filter **and** RLS (PR-B) | Verified — tenant-isolation pack, `RlsIsolationTest` |
| 6 | Client forges `X-Org-Id` / identity | gateway strips + injects | Verified — `IdentityHeadersRequestWrapperTest`, `GatewayAuthIntegrationTest` |
| 7 | Privilege escalation across surfaces | platform vs tenant role/route split | Verified — `GatewayAuthIntegrationTest` |
| 8 | Credential brute-force / enumeration | per-IP login/refresh/signup limits; no user enumeration | Verified — Phase 25 suite, `GatewayWriteRateLimitTest` |
| 9 | Write flooding by an authed user | per-user-per-org write ceiling → 429 | Verified — `GatewayWriteRateLimitTest` (PR-A) |
| 10 | SQL injection | parameterised JDBC / JPA everywhere; no string-built SQL | Verified — code review; RLS uses `set_config(?)` |
| 11 | Secrets in source / images | gitleaks gate; SOPS-encrypted deploy secrets | Verified — `security.yml` (PR-A), Phase 28 SECRETS.md |
| 12 | Vulnerable dependencies / image | Trivy fs (fails fixable CRITICAL) + image scan | Verified — `security.yml`, `release.yml` (PR-A) |
| 13 | PII in logs | `LogSanitizer` masking | Verified — Phase 27 masking test |
| 14 | Data-subject / offboarding obligations | per-service purge + export, dual-control offboarding | Verified — Phase 26 suites |
| 15 | Service-to-service spoofing on the LAN | internal-only network (no service-auth) | **Operator** — network isolation; upgrade to mTLS if topology changes |
| 16 | Transport encryption (TLS) | 443→gateway termination | **Operator** — Phase 28 DEPLOYMENT.md |
| 17 | Secret rotation *execution* + external scan / pen-test | runbooks provided; execution is credentialed | **Operator** — runbook above, SECRETS.md |
| 18 | Backup integrity / restore | scripted backup + restore rehearsal | **Operator-run** — Phase 28 BACKUPS.md |

## Phase 29 security sign-off

Quality Gate #2 (pre-production hardening) is complete across three PRs:

- **PR-A** — CI scan gates (dependency/secret/image), gateway per-user-per-org write limits, failure-mode pack.
- **PR-B** — PostgreSQL RLS as the independent second isolation lock, proven on real infra.
- **PR-C** — dual-accept JWT key rotation, the internal-trust posture statement, and this self-assessment.

**Code-side security posture: signed off for MVP pre-production.** Items #15–#18 in the checklist are the
**operator handoff** — network isolation, TLS termination, secret-rotation *execution*, backup/restore
rehearsal, and commissioning an external penetration test. Each has a runbook in this repo; none can be
proven from source, so they are owned by whoever operates the deployment. Phase 30 (performance validation
+ production cutover) picks up from here.

## Red-team audit remediation

Findings from the red-team security audit, and how each was resolved. The JWT scheme stays symmetric
HS256 by design (the audit's asymmetric suggestion was explicitly out of scope) — SEC-006 hardens the
secret handling only.

| ID | Finding | Fix | Status |
|---|---|---|---|
| **SEC-002** | Intra-tenant IDOR / PII exposure in `/api/users` lookups | Gateway-origin guards on `UserLookupController` (`getUser` admin-or-self; `ids`/`guardians`/`recipients` admin-only); headerless internal calls unchanged | ✅ fixed + tests |
| **SEC-001** | Rate-limit bypass via spoofable `X-Forwarded-For`; no per-account lockout | `trusted-proxy-count` — take the Nth-from-right XFF hop, ignore XFF by default (use socket); `LoginAttemptLimiter` per-account (org:email) 429 lockout, IP-independent, enumeration-safe | ✅ fixed + tests |
| **SEC-006** | Committed dev JWT secret; no fail-fast if unset in prod | `JwtSecretValidator` (kernel, auto-configured where a secret is set): aborts startup on a <32-byte secret, or the committed dev default under a `prod` profile. Never logs the secret. HS256 unchanged | ✅ fixed + tests |
| **SEC-004** | Base compose publishes all ports on `0.0.0.0` with weak creds | Every published port bound to `127.0.0.1`; header noting the base file is loopback-only-dev and the deploy overlay is the off-host path | ✅ fixed |
| **SEC-003** | RLS "second lock" inert: off by default + app connects as DB superuser | Non-superuser `aulara_app` role (`NOSUPERUSER NOBYPASSRLS`, owns each schema) in `postgres-init.sql`; services connect as it; `aulara.rls.enabled` defaults **true** (env-overridable). Mechanism proven by `RlsIsolationTest`; full-stack RLS-on is the staging soak (operator) | ✅ fixed (soak = operator) |
| **SEC-007** | Unauthenticated gateway actuator (`gateway`, health details) | Dropped the `gateway` endpoint from exposure; `show-details: when_authorized` | ✅ fixed |
| **SEC-008** | Email normalization inconsistency (create vs provision vs login) | Central `normalizeEmail` (trim+lowercase) on every write/read path; case-insensitive unique index `uq_users_org_lower_email` | ✅ fixed + tests |
| **SEC-009** | Org/slug enumeration oracle in signup | Blunted by fixing SEC-001 (the throttle that gates it is no longer XFF-bypassable); acknowledged as inherent | ✅ mitigated (via SEC-001) |
| **REL-002** | `open-in-view` defaults true | `spring.jpa.open-in-view: false` in the shared config (reads map to DTOs inside the tx) | ✅ fixed |

### Assessed and deferred (with rationale)

- **SEC-005 — no service-to-service auth** (accepted-risk in the audit). Its **short-term** mitigation is
  now **done**: the network is closed (SEC-004) *and* RLS is active under a non-superuser role (SEC-003),
  so a forged `X-Org-Id` is scoped to that one org rather than everyone. The **medium-term** mitigation
  (mTLS or signed internal calls) is a deliberate architectural change, deferred and accepted for the
  single-VM topology — the internal-trust posture above documents the exact upgrade trigger.
- **REL-001 — `GenerationType.IDENTITY` disables JDBC insert batching.** A write-throughput ceiling only
  at bulk-insert scale, not a correctness or security issue. Migrating every entity to `SEQUENCE` +
  `reWriteBatchedInserts` is a broad change best validated against the Phase 30 load rig; deferred to the
  fix-pass ([PERFORMANCE.md](PERFORMANCE.md)) so any change ships with a before/after number.
- **REL-003 — N+1 in guardian/children lookups.** Latency/DB-load only, on small per-tenant fan-outs.
  Batching (single `IN` / `JOIN FETCH`) is a perf refactor to validate with the load rig, not a
  pre-production blocker; deferred to the same fix-pass.
- **REL-004 — limiters fail open on a Redis outage** (accepted tradeoff — availability over the abuse
  ceiling). The fail-open branch already logs an alarm (`log.warn`) for alerting; a local fallback bucket
  is an optional future enhancement.
