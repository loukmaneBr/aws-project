# Public Org Signup & Trial Onboarding (BUILD_PLAN_V3 Phase 25)

The approved front door: a stranger with an email address reaches "marking attendance in their own
trial org" with zero operator involvement. This is the **phased amendment** to the
no-public-registration rule — **org-owner signup only**; in-org accounts stay admin-created, and
in-org self-registration remains permanently rejected.

## The funnel

```
POST /api/signup                      (open, throttled)
  └─ org shell: PENDING_VERIFICATION + default branch      — inert: no trial, no events
  └─ owner provisioned in user-service, INACTIVE           — login refused
  └─ verification token minted (SHA-256 hash stored)       — raw token only in the email link
  └─ verification email via notification-service (Phase 24)

POST /api/signup/verify {token}       (open, throttled)
  └─ org → TRIAL + trial subscription (Phase 17 machinery)
  └─ OrganizationCreated + BranchCreated fire NOW           — deferred by design (see below)
  └─ owner activated                                        — login enabled, slug-scoped

POST /api/signup/resend {slug}        (open, throttled, enumeration-safe)
```

**`OrganizationCreated` fires at activation, not at signup.** Downstream services materialize
registry read-models from that event; an unverified shell must not exist anywhere but
organization_db, or 10k junk signups would smear residue across every service. A PENDING org is
invisible to the platform until it is real.

### State machine

`PENDING_VERIFICATION → TRIAL` (verify) — then the Phase 17 lifecycle as before
(`TRIAL → ACTIVE / PAST_DUE / SUSPENDED / ARCHIVED`). The only other exit from PENDING is the
**never-activated purge**: shells older than `aulara.signup.purge-after-days` (default 7) are removed
nightly — owner accounts in user-service (hard-delete; they never activated), tokens, branch, org
row. Each org in its own transaction; run-logged. Real offboarding of live tenants is Phase 26.

## Abuse controls (this is the platform's public write surface)

- **Per-IP throttle** at the gateway: all five open funnel paths (`/api/signup`, `verify`, `resend`,
  `forgot-password`, `reset-password`) share the `signupRateLimiter` bucket
  (default 10/hour per IP — these are once-in-a-while actions for a legitimate human). Same
  fail-open Redis fixed-window as login (Phase 04/14).
- **Email verification** gates activation; token TTL `aulara.signup.token-ttl-hours` (default 48).
- **Disposable-domain denylist** (`aulara.signup.disposable-domains`): a config-driven hook, extended
  without a deploy — deliberately a hook, not an exhaustive filter.
- **Slug rules**: DNS-safe (3–50, lowercase/digits/hyphens), reserved-word list (Phase 02's
  `SlugValidator`), uniqueness. Slug-squatting pressure is bounded by the same per-IP throttle.
- **CAPTCHA integration point**: the gateway's open-path check is the seam — a CAPTCHA verifier slots
  in front of `signupRateLimiter` as one more gate on the same five paths. **Activation is a go-live
  decision** — wired only if scripted pressure appears.
- **Never-activated purge** is the second line: whatever a distributed attack slips past the
  throttle becomes a shell that evaporates within the horizon, leaving no residue.

## Enumeration posture (documented behaviour, tested)

| Surface | Behaviour |
|---|---|
| `signup` slug taken | **explicit 409 `slug_taken`** — inherently an oracle; accepted, throttled, logged |
| `verify` bad/expired/used token | uniform 400 `verification_expired` — no distinction leaked |
| `resend` unknown/active slug | same 202 as a pending one — no oracle |
| `forgot-password` unknown slug/email/inactive | same 202 — no oracle |
| tenant login (unchanged) | generic 401 for bad password / unknown user / suspended org |

## Self-service password recovery (R1-A)

`POST /api/users/forgot-password {slug,email}` → 202 always; if the account exists and is active, a
reset email (Phase 24 machinery) carries a 256-bit single-use token (2h TTL, SHA-256 hash stored).
`POST /api/users/reset-password {token,newPassword}` sets the password, marks the token used, and
**revokes every refresh family** — a reset is a compromise response, so no prior session survives it
(outstanding access tokens lapse within the hour, the same tradeoff as deactivation).

## Slug-mandatory login (transition flag retired)

`aulara.auth.default-org-fallback` now defaults **false**: login without an `organizationSlug` is a
400. Org #1's users are unaffected — their slug has existed since Phase 02; the guide's login call
simply includes it (guide v2). The rollout-window fallback remains available as an explicit opt-in
for any straggling deployment.

## Operator visibility (the founder's funnel view)

`GET /api/platform/organizations?status=PENDING_VERIFICATION` filters the console list; every funnel
transition logs a `FUNNEL` line (signup, verify, resend, rejected-slug) — the day-one signup /
verification / activation counters, grep-able until Phase 28 wires real metrics.

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `aulara.signup.token-ttl-hours` | 48 | verification-token lifetime |
| `aulara.signup.verify-link-base` | `https://app.aulara.app/verify` | emailed link base |
| `aulara.signup.purge-after-days` | 7 | never-activated purge horizon |
| `aulara.signup.purge-cron` | `0 30 3 * * *` | nightly purge schedule |
| `aulara.signup.disposable-domains` | small seed list | denylist hook |
| `aulara.auth.signup-rate-limit.max-attempts` | 10 | per-IP funnel budget |
| `aulara.auth.signup-rate-limit.window-seconds` | 3600 | funnel window |
| `aulara.auth.reset-token-ttl-hours` | 2 | password-reset token lifetime |
| `aulara.auth.reset-link-base` | `https://app.aulara.app/reset` | reset link base |
| `aulara.auth.default-org-fallback` | **false** (was true) | slug-mandatory login |

## Out of scope (by design)

Self-serve plan changes/billing (P2, owner-gated), in-org self-registration (permanently rejected),
marketing-site concerns (not backend).
