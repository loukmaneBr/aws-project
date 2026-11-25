# Bulk import API (Excel / CSV)

Lets a **school administrator** onboard many records from an existing spreadsheet instead of typing each
one. The flow is deliberately two-step — **upload → preview**, then an **explicit confirm** — so nothing
is ever written to the database from an uploaded file without the administrator seeing and approving it.

Served by **user-service**. Reuses the existing auth, tenant, RLS, and audit machinery — no new
authentication or authorization system. See [SECURITY.md](SECURITY.md) / [TENANCY.md](TENANCY.md).

---

## Supported import types

| `type` | Creates | Roles | Notes |
|---|---|---|---|
| `STAFF` (default) | Personnel with a login | `TEACHER`, `STAFF`, `BRANCH_MANAGER` | The columns below. |

Every imported account is created through the same path as the "New User" form, so it inherits all of its
validation and profile creation. **No password is read from the file**: each account gets a generated,
unguessable one and the person sets their own via **Forgot password**.

> Not yet supported (same framework, deferred): **students** (guardian/minor-student linkage is a distinct
> model), and **subscriptions / classes** (owned by other services — the same preview→confirm pattern would
> live there). See *Remaining limitations*.

---

## Authentication & authorization

- Standard gateway JWT — the app calls these endpoints with the administrator's bearer token, exactly like
  every other `/api/users/**` call. No separate import credential.
- **Admin-only**: `OWNER` or `ORG_ADMIN` (`requireAdmin()`). Staff, teachers and parents get **403**.
- **Tenant-scoped**: the organization is always the caller's (from the token/context), **never** the file.
  An import job resolves only within its own tenant — another org's job id is an indistinguishable **404**,
  enforced by both the org-scoped query and Row-Level Security.

---

## Endpoints

### 1. Upload → preview

```
POST /api/users/imports          (multipart/form-data)
  ?type=STAFF                     optional, default STAFF
  file=<the .xlsx or .csv file>   the "file" part
```

Parses and validates the file and **stages** it — nothing is written to the domain. **201** with the
preview:

```json
{
  "jobId": 42,
  "type": "STAFF",
  "filename": "staff.csv",
  "status": "PREVIEWED",
  "counts": { "total": 5, "valid": 3, "invalid": 1, "duplicate": 1 },
  "rows": [
    { "rowNumber": 2, "status": "VALID",     "values": { "name": "Alice Adams", "email": "alice@school.test", "role": "TEACHER", "subjectArea": "Mathematics" }, "errors": [] },
    { "rowNumber": 4, "status": "INVALID",   "values": { "name": "", "email": "x@school.test", "role": "STAFF" }, "errors": ["name is required"] },
    { "rowNumber": 6, "status": "DUPLICATE", "values": { "name": "Bob", "email": "bob@school.test", "role": "STAFF" }, "errors": ["a user with this email already exists"] }
  ]
}
```

### 2. Re-fetch a preview

```
GET /api/users/imports/{jobId}
```
The same preview shape. **404** if the job is unknown or belongs to another tenant.

### 3. Confirm (commit)

```
POST /api/users/imports/{jobId}/confirm
```

Creates every **VALID** row in **one transaction**. **200**:

```json
{ "jobId": 42, "status": "COMMITTED", "created": 3, "skipped": 2, "message": "Created 3 record(s); skipped 2 (invalid or duplicate)." }
```

- **409** if the job was already processed. **404** if unknown / another tenant.
- If an unexpected error occurs mid-commit (e.g. a duplicate created between preview and confirm), the
  **whole import is rolled back** — no partial writes — the job is recorded `FAILED`, and the response is
  **400**.

### 4. Import history

```
GET /api/users/imports?page=0&size=20
```
A page of the caller org's jobs — who imported what, when, and the outcome. Carries **no** row-level PII
(the staged rows are gone by the time a job is committed/failed/expired).

---

## STAFF file format

A header row (case-insensitive; spaces/underscores ignored, so `Subject Area` == `subjectArea`) then one
row per person.

| Column | Required | Rule |
|---|---|---|
| `name` | ✔ | non-blank |
| `email` | ✔ | valid address; unique within the tenant and within the file |
| `role` | ✔ | one of `TEACHER`, `STAFF`, `BRANCH_MANAGER` |
| `phone` | – | optional |
| `subjectArea` | – | **TEACHER only** (an error on any other role) |

### Validation & row verdicts

- **Missing a required column** rejects the whole file (**400**) — a structural error.
- **VALID** — passes every rule; created on confirm.
- **INVALID** — a bad value (missing name, malformed email, unknown/forbidden role, `subjectArea` on a
  non-teacher). Reported with reasons and **skipped**.
- **DUPLICATE** — the email already exists in the tenant, or is repeated earlier in the file. Reported and
  **skipped** — never turned into an unintended second account.

---

## Security properties

- **Tenant isolation** — org from context only; org-scoped queries + RLS on `import_jobs`. A cross-tenant
  job id is a 404.
- **Malicious/invalid files** — a byte cap (5 MB), a **2000-row** cap, a 32-column cap, and POI's zip-bomb
  guard, all applied before any domain logic. A wrong type, garbage bytes, an empty file, or an over-long
  file all return a clean **400**, never a 500.
- **Atomicity** — confirm is a single transaction; any failure rolls the entire import back.
- **No sensitive data retained or leaked** — no password is read from the file; imported accounts get a
  generated one (never logged or returned). Uploaded rows are staged only until confirm and then dropped;
  an un-confirmed preview is purged after `aulara.imports.stale-preview-hours` (default 24 h). Audit and
  logs record counts, filename and actor — never row contents.
- **Audit & history** — `import.previewed` / `import.committed` / `import.failed` audit entries, plus the
  `import_jobs` history table.

---

## For the Flutter developer

- `POST` the file as `multipart/form-data` with a **`file`** part; the admin's bearer token as usual.
- Render `counts` + `rows` for review; only call **confirm** on the user's explicit action.
- Treat **400** on upload as "bad file" (show the message), **403** as "not an administrator", **404** on a
  job as "not found", **409** on confirm as "already imported".
- The gateway forwards multipart; its and user-service's size limits are `IMPORT_MAX_FILE_SIZE` (5 MB
  default).

---

## Schema

`V14__imports.sql` adds `import_jobs` (org-scoped, **RLS-secured** like the identity tables): the job
record + counts + `uploaded_by`, a `staged_rows` blob (JSON, nulled on commit/fail/expire), and status
`PREVIEWED | COMMITTED | FAILED | EXPIRED`.

## Remaining limitations

- **Types**: STAFF (TEACHER/STAFF/BRANCH_MANAGER) only. Student import (guardian/minor linkage) and
  subscription/class import (other services) are the next increments on the same framework.
- **Duplicate policy** is skip-only (never update-in-place) — the safe default.
- **Update/enrich existing records** and **undo a committed import** are out of scope.
- Row cap 2000 / file cap 5 MB per upload (configurable) — split larger datasets.
