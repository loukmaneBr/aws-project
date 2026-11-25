# Roles & permissions

The authorization model as of **BUILD_PLAN_V3 Phase 05** (role model v2). Roles come from the
trusted `X-User-Role` header the gateway derives from the JWT. The former single `ADMIN` role is now
**`ORG_ADMIN`**; the organization owner is a distinct **`OWNER`**.

## Roles

| Role | Who | Scope |
|---|---|---|
| `OWNER` | The organization owner | Org-wide; the only role for billing/plan, admin management, org deletion |
| `ORG_ADMIN` | Administrators the owner appoints | Org-wide administration (everything except owner-only powers) |
| `BRANCH_MANAGER` | Runs one location day-to-day | Optionally branch-scoped (see below) |
| `STAFF` | Front desk / reception | Optionally branch-scoped |
| `TEACHER` | Teaches courses/sessions | Own courses/sessions; optionally branch-scoped |
| `PARENT` | Guardian of ≥1 student | Own children only |
| `STUDENT` | Adult student (minors have no login) | Self only |

**Branch scoping:** `BRANCH_MANAGER`, `STAFF` and `TEACHER` may be limited to specific branches via
`user_branches`; **no rows means organization-wide** access. Assignments are validated against the
local branch read-model (fed by `branch.*` registry events).

## Capability matrix (current)

| Capability | OWNER | ORG_ADMIN | BRANCH_MANAGER | STAFF | TEACHER | PARENT | STUDENT |
|---|:--:|:--:|:--:|:--:|:--:|:--:|:--:|
| Create `OWNER` / `ORG_ADMIN` accounts | ✅ | — | — | — | — | — | — |
| Create staff / teacher / parent / student | ✅ | ✅ | — | — | — | — | — |
| Deactivate / reactivate users | ✅ | ✅ | — | — | — | — | — |
| Search users, user stats | ✅ | ✅ | — | — | — | — | — |
| Courses / enrollment admin | ✅ | ✅ | — | — | — | — | — |
| Sessions / attendance / change-request decisions | ✅ | ✅ | — | — | own | — | — |
| Subscriptions / payments admin | ✅ | ✅ | — | — | — | — | — |
| View schedule & attendance (read scope) | ✅ | ✅ | ✅ | ✅ | own | children | self |
| Renew immediately | ✅ | ✅ | — | — | — | request | request |
| Org status / plan / billing / deletion | ✅ | — | — | — | — | — | — |
| Import personnel (Excel/CSV bulk) | ✅ | ✅ | — | — | — | — | — |
| Opt the center in/out of the public directory | ✅ | ✅ | — | — | — | — | — |
| Data export / request offboarding | ✅ | — | — | — | — | — | — |

Invariant: an organization always has **≥1 active `OWNER`** — the last one cannot be deactivated.

## Surfaces outside this per-user matrix

- **Center signup** (`POST /api/signup*`) is **public/unauthenticated** — it *creates* the first `OWNER`
  of a new org; it has no caller role. Throttled and enumeration-safe. See [SIGNUP.md](SIGNUP.md).
- **Public school directory** (`GET /api/public/schools*`) is **public/unauthenticated** and read-only;
  it exposes only opted-in centers' whitelisted fields. See [PUBLIC_DIRECTORY.md](PUBLIC_DIRECTORY.md).
- **Bulk import** endpoints (`/api/users/imports*`) use the same admin-level gate as user creation
  (`requireAdmin()`); imported accounts get a generated password. See [IMPORT.md](IMPORT.md).
- **Platform console** (`/api/platform/**`, `PLATFORM_ADMIN`) is the cross-tenant operator surface,
  **outside** this tenant RBAC model entirely.

## Notes & scope

- Admin-level gates use `CurrentUserContext.requireAdmin()` (OWNER or ORG_ADMIN); owner-only gates
  use `requireOwner()`.
- `BRANCH_MANAGER` / `STAFF` currently share the admin-level **read** scope for schedule and
  attendance (operational front-desk visibility). Finer-grained staff *write* permissions and
  branch-limited enforcement are refined in later phases (branch-scoped queries land with the
  scheduling work; a `STAFF` finance-visibility flag is a P2 item).
- Platform operators (`PLATFORM_ADMIN`) are **outside** this tenant model — they operate the
  cross-tenant control plane and never carry a tenant/org context.
