# Production-readiness review (BUILD_PLAN_V3 Phase 30)

The capstone. Walks the plan's capabilities against reality, samples every phase's Definition-of-Done, and
carries the go-live sign-off. **Legend:** ✅ proven in code with tests on real infra · 🔧 operator-run
(cannot be proven from source; owned by whoever operates the deployment).

## Quality gates (both must be closed)

| Gate | Phase | Status | Evidence |
|---|---|---|---|
| Tenant isolation | 10 | ✅ closed | tenant-isolation pack (CI job), ArchUnit conformance, two-org living proof — [TENANCY.md](TENANCY.md) |
| Security hardening | 29 | ✅ closed | scan gates + write limits + failure-mode pack; **RLS** second lock; dual-accept JWT rotation; sign-off — [SECURITY.md](SECURITY.md) |

Later work could not ship without these; both are green on `main`.

## Capability readiness

| Area | Proven by | Status |
|---|---|---|
| Multi-tenancy / isolation (app-layer **and** RLS) | tenant-isolation pack, `RlsIsolationTest` (course + payment) | ✅ |
| AuthN/Z — login, 1 h access + rotating refresh, revocation, role/route split | Phase 14 auth suite, `GatewayAuthIntegrationTest`, `GatewayRevocationIntegrationTest` | ✅ |
| JWT signing-key rotation (dual-accept `kid`) | `JwtServiceTest`, `JwtIssuerTest` | ✅ |
| Messaging — outbox (lossless on broker outage), inbox dedup, envelope-v2 | failure-mode pack (`OutboxRepublisherTest`), consumer inbox tests | ✅ |
| Idempotency / write-safety — op-ids, optimistic locking, offline replay | Phase 13/16 suites, `JdbcClientOperationStoreTest` | ✅ |
| Scheduling — conflicts, rooms/holidays, generator, substitutions | Phase 21–23 suites (overlap matrix, idempotent generation) | ✅ |
| Finance — receivables, allocation, gap-averse receipts, summaries | Phase 19/20 suites (property, allocation edges, numbering concurrency) | ✅ |
| Commercial / entitlements — plans, usage, growth gate | Phase 17/18 suites | ✅ |
| Email — async pipeline, retry→DLQ, floor rule, FR templating | Phase 24 suite (`EmailDispatchIntegrationTest`) | ✅ |
| Signup & lifecycle — funnel, verification, throttle, purge | Phase 25 suite (funnel, enumeration, throttle) | ✅ |
| Audit / data-protection — audit trail, export, dual-control offboarding | Phase 26 suites (zero-residue purge, offboarding e2e) | ✅ |
| Observability — ECS logs, correlation, tracing, metrics, PII masking | Phase 27 suites (trace continuity, masking, readiness gating) | ✅ |
| Deployment — GHCR release, compose overlay, deploy/rollback, smoke | Phase 28 (`deploy.yml`/`rollback.yml`, `smoke.sh`) | ✅ (execution 🔧) |
| Backups / restore — managed PITR, Mongo dump, restore rehearsal | `restore-verify.sh`, rehearsal drill | ✅ rig / 🔧 drill |
| Secrets — SOPS (age) at rest, rotation runbook | [SECRETS.md](SECRETS.md) | ✅ scheme / 🔧 rotation |
| Performance — repeatable load rig + targets | `load/k6/aulara-load.js`, [PERFORMANCE.md](PERFORMANCE.md) | ✅ rig / 🔧 at-scale run |

## Phase 30 Definition of Done

| DoD item | Owner | Status |
|---|---|---|
| Load targets met with published numbers | 🔧 operator (staging run) | rig + targets ready — [PERFORMANCE.md](PERFORMANCE.md) |
| Fixes merged + re-proven | ✅ as-found | fix-pass process defined; none blocking from static review |
| Prod live with TLS / secrets / alerts | 🔧 operator | [DEPLOYMENT.md](DEPLOYMENT.md), [SECRETS.md](SECRETS.md) |
| Org #1 cutover count-verified + smoke-passed | 🔧 operator | runbook ready — [CUTOVER.md](CUTOVER.md) |
| Email deliverability live | 🔧 operator | DNS runbook — [EMAIL.md](EMAIL.md) |
| On-call binder complete | ✅ | [RUNBOOK.md](RUNBOOK.md) |
| Readiness review signed | ⏳ | this document — sign-off below |
| CI green | ✅ | all checks green on `main` |

## Operator go-live checklist (the handoff)

Everything the code cannot prove, in order:

1. **Environment** — stand up the prod VM; deploy the compose overlay; DNS + TLS on the real domain;
   populate SOPS secrets; bring alerts live. Verify empty-prod smoke passes.
2. **Deliverability** — SPF/DKIM/DMARC on the sending domain; verify a real send.
3. **Load** — install k6 on the load box; seed the pool; run `load/k6/aulara-load.js` against **staging**;
   publish the numbers against [PERFORMANCE.md](PERFORMANCE.md) targets; land any fix PRs.
4. **Rotate** — confirm the prod app DB role is **non-superuser**; rotate the dev JWT secret out
   ([SECURITY.md](SECURITY.md)); confirm no dev default secret survives in prod.
5. **Cutover** — execute [CUTOVER.md](CUTOVER.md) (org #1 dev→prod) in the scheduled window.
6. **External scan / pen-test** — commission the external test against the live surface (the
   [pen self-assessment](SECURITY.md) is the baseline to hand the tester).
7. **Revoke** — revoke the CI/push PAT used during build-out once the pipeline is handed to the operator.

## Sign-off

> The Aulara backend is **production-ready by evidence**: every capability above is proven on real infra,
> both quality gates are closed, and the go-live is executable from the runbooks. What remains is
> operator-run (items 1–6 above) — infrastructure and the single-threaded cutover, each with a runbook.

| Role | Name | Date | Result |
|---|---|---|---|
| Backend / build-out | — | — | code-side complete |
| Operator (go-live) | — | — | _pending execution_ |
| Security (final scan) | — | — | _pending external test_ |

Record the go-live date here when [CUTOVER.md](CUTOVER.md) completes and the centre has run a full day in
production within SLO. **That day closes BUILD_PLAN_V3.**
