# Public school directory API

The public, **unauthenticated** surface the Flutter app uses for its main entry screen: a searchable
directory of participating schools and a per-school public profile. This is the only part of Aulara
readable without a token.

It is served by **organization-service** and reads only the cross-tenant `organizations` registry —
never any per-tenant data. See [SECURITY.md](SECURITY.md) and [TENANCY.md](TENANCY.md) for the isolation
model this builds on; nothing here weakens it.

---

## Opt-in, private by default

A school does **not** appear in the directory until its owner/admin turns listing on. The default is
private. A listed school is shown only while it is in a **listable lifecycle state** — `ACTIVE` or
`TRIAL`. A school that is pending verification, past-due, suspended, or archived is withheld even if it
had opted in.

Visibility is controlled from the existing authenticated tenant surface — no new auth:

```
PATCH /api/organization        (role: OWNER or ORG_ADMIN, gateway-authenticated)
{
  "publicListed": true,               // the opt-in switch (default false)
  "publicCity": "Casablanca",         // optional; "" clears it, null leaves it unchanged
  "publicDescription": "Est. 1998"    // optional; "" clears it, null leaves it unchanged
}
```

The authenticated organization response (`GET`/`PATCH /api/organization`) echoes `publicListed`,
`publicCity`, and `publicDescription` so the owner UI can show and edit the current settings.

---

## Endpoints

Both are **`GET`, no `Authorization` header, no tenant context**. The gateway admits `GET /api/public/**`
without a token and strips every client-supplied identity header (so a forged `X-Org-Id` is inert). Only
`GET` is public; any other method under `/api/public/**` is rejected with 401 at the gateway.

### 1. Browse the directory

```
GET /api/public/schools
```

| Query param | Type | Default | Notes |
|---|---|---|---|
| `q` | string | — | Free-text search, case-insensitive, matched against **name** and **city**. |
| `city` | string | — | Case-insensitive substring filter on the public city. |
| `page` | int | `0` | Zero-based page index. |
| `size` | int | `20` | Page size. **Clamped server-side to a maximum of 50.** |

**200 response** — a stable page envelope:

```json
{
  "content": [
    { "slug": "bright-minds", "name": "Bright Minds Academy", "city": "Casablanca", "timezone": "Africa/Casablanca" }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

Results are ordered by name (ascending). An empty directory (or a query that matches nothing) returns
`content: []` with `totalElements: 0` — never an error.

### 2. Open one school's profile

```
GET /api/public/schools/{slug}
```

`{slug}` is the school's stable, URL-safe public identifier (the same slug used for branded login).

**200 response:**

```json
{
  "slug": "bright-minds",
  "name": "Bright Minds Academy",
  "city": "Casablanca",
  "timezone": "Africa/Casablanca",
  "description": "A welcoming maths and science centre, est. 1998."
}
```

**404** if the slug is unknown, **or** the school is private, **or** it is not in a listable state. These
are deliberately indistinguishable — the endpoint is not an oracle for the existence of private schools.

---

## The public field whitelist

These are the **only** fields any public endpoint returns. The list is defined in code by the
`PublicSchoolSummary` / `PublicSchoolProfile` records and the two mappers in `OrganizationMapper`.

| Field | Source | In list | In profile |
|---|---|:--:|:--:|
| `slug` | `organizations.slug` | ✓ | ✓ |
| `name` | `organizations.name` | ✓ | ✓ |
| `city` | `organizations.public_city` (curated, opt-in) | ✓ | ✓ |
| `timezone` | `organizations.timezone` | ✓ | ✓ |
| `description` | `organizations.public_description` (curated, opt-in) | — | ✓ |

**Never exposed publicly** — and enforced by only ever reading the registry table:

- the internal numeric organization id (the public identity is `slug`);
- lifecycle `status`, timestamps (`createdAt`/`updatedAt`), offboarding/archival state;
- any commercial data — plan, band, subscription, invoices, usage counts;
- **branches and their addresses** (a row-secured tenant table) — the public "location" is the curated
  `public_city`, not a branch's street address;
- any student, teacher, staff, or other tenant-scoped record (none of which even live in this service).

**Why the whitelist is the whole defence here:** the public endpoint runs with no tenant in context, and
under Row-Level Security a no-tenant connection uses the maintenance-bypass (`app.current_org = 0`), which
would **not** shield a tenant table. So the public read is kept entirely on the non-row-secured
`organizations` registry and mapped through the whitelist above — it never touches a tenant table at all.

---

## For the Flutter developer

- **Base URL** is the gateway (`http://localhost:8080` in dev). Call `/api/public/...` with no auth.
- **CORS:** mobile builds are unaffected (CORS is browser-only). A Flutter **web** build's origin must be
  added to `CORS_ALLOWED_ORIGINS` on the gateway (dev already allows `localhost:3000` and `5173`).
- **Pagination:** always read `totalPages`/`totalElements` from the envelope; never assume you received
  everything — `size` is capped at 50.
- **Deep links:** route on `slug`. A 404 from the profile endpoint means "not publicly available" — show a
  generic "school not found", not "this school is private" (preserve the no-oracle property).
- **Rate limiting:** public reads are not throttled at the gateway today; put the directory behind your
  CDN/edge cache in production. Listings change rarely, so they cache well.

---

## Schema

`V11__public_directory.sql` adds to `organizations`:

| Column | Type | Notes |
|---|---|---|
| `public_listed` | `boolean not null default false` | opt-in switch; private by default |
| `public_city` | `varchar(120)` null | curated public location |
| `public_description` | `varchar(1000)` null | curated public blurb |

Plus a partial index `idx_organizations_public on organizations(name) where public_listed = true` for the
directory's hot path.
