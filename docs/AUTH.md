# Authentication — contract v2 (BUILD_PLAN_V3 Phase 14)

> **Breaking change.** v1 issued a single 24-hour access token with no way to renew or revoke it short
> of the Redis blacklist. v2 issues a **1-hour access token** plus a **rotating refresh token**. This
> break was executed deliberately at Phase 14, while no UI exists and this document is the only
> consumer.

## The model in one paragraph

Logging in creates a **family** — one family per login, i.e. per device. The family issues a chain of
refresh tokens: each refresh **rotates** the current one and returns its successor. Access tokens stay
short-lived (1h) so a leaked one expires quickly; the refresh token is what keeps a session alive for
up to 30 days. If a token that was *already rotated* is ever presented again, that is proof it leaked —
the entire family is revoked on the spot.

## Endpoints

| Endpoint | Auth | Notes |
|---|---|---|
| `POST /api/users/login` | open (rate-limited) | Returns access + refresh tokens. |
| `POST /api/users/refresh` | open (rate-limited) | Body `{"refreshToken": "..."}`. Returns a new access token and a **new** refresh token. |
| `POST /api/users/logout` | bearer | Blacklists the access token's `jti`; supplying `{"refreshToken": "..."}` also revokes that device's family. |
| `POST /api/users/me/password` | bearer | `{"currentPassword", "newPassword", "refreshToken"?}` — signs out every **other** device. |

`login` and `refresh` are the only open tenant paths at the gateway (plus `/api/platform/login`).
Refresh must be open by construction: a client calls it precisely when its access token has expired,
and it authenticates with the refresh token itself rather than a bearer.

### Login / refresh response

```json
{
  "token": "<1h access JWT>",
  "refreshToken": "<opaque 256-bit token>",
  "role": "PARENT",
  "userId": 42,
  "expiresInSeconds": 3600
}
```

`expiresInSeconds` lets a client refresh *proactively* rather than waiting for a 401.

## Client rules

1. Send the access token as `Authorization: Bearer <token>`.
2. Refresh before expiry (or on a 401), then **replace the stored refresh token with the new one** —
   the old one is dead the moment it is exchanged.
3. Never run two refreshes concurrently on one device. Two in-flight refreshes with the same token
   look exactly like a leak, and the second one will kill the family. Serialise them.
4. On `refresh_reused` or `refresh_revoked`, discard the session and send the user to sign in.

## Error codes

Refusals are HTTP **401** with a machine-readable `code` in the error body:

```json
{ "status": 401, "message": "...", "path": "/api/users/refresh", "code": "refresh_reused" }
```

| Code | Meaning | Client action |
|---|---|---|
| `refresh_invalid` | Unknown or malformed token. | Sign in again. |
| `refresh_expired` | Past its 30-day life. | Sign in again. |
| `refresh_reused` | An already-rotated token was presented — **the family has just been revoked**. | Sign in again; treat as a possible compromise. |
| `refresh_revoked` | Family already revoked (logout, password change, deactivation, or a sibling's reuse). | Sign in again. |

## Why rotation with reuse detection

A refresh token is long-lived, so a stolen one is worth far more than an access token. Rotating on
every use means a stolen token is only useful until the legitimate client refreshes once. After that,
whoever presents the superseded token — thief or victim — proves the token leaked, and the family dies.
Both parties are signed out. That is the correct outcome: the alternative is silently letting an
attacker ride alongside the real user.

## Revocation surfaces

| Event | Effect |
|---|---|
| Logout | Access `jti` blacklisted (Redis, until expiry) + that family revoked (database). |
| Password change | Every **other** family revoked; the calling device keeps its session if it presents its refresh token. |
| Deactivation | Per-user Redis block **and** all refresh families revoked in the database. |
| Reuse detected | The offending family revoked. |

The database-side revocation on deactivation is deliberate defence in depth: without it a deactivated
user could keep minting access tokens indefinitely, so the worst case is one access-token lifetime — **a
deactivated user is fully locked out within 1 hour even with Redis down**, which is this phase's
completion criterion.

M3: the Redis blacklist check now **fails closed by default** (`aulara.auth.revocation.fail-closed=true`)
— if a revocation check cannot reach Redis the request is rejected (401), so a revoked or deactivated
token can never ride out a cache outage. The trade-off is that a Redis outage rejects *all* authenticated
traffic, so run Redis HA and alert on `aulara.failclosed{component=revocation}`. Set the property to
`false` to restore the availability-first fail-open behaviour (bounded by the 1h token TTL), which still
increments `aulara.failopen{component=revocation}`.

## Storage and limits

- Only the **SHA-256 hash** of a refresh token is stored; the plaintext exists solely in the response.
  The token is 256 bits from `SecureRandom`, so it needs no slow KDF (unlike a password, it is not
  guessable).
- **Device cap**: 5 live families per user (`REFRESH_MAX_DEVICES`); a sixth login signs out the
  least-recently-used device.
- **Retention**: expired rows are purged nightly, 7 days past expiry.

## CORS

Configured at the gateway, allow-list based, **empty by default** — no browser origin may call the API
until one is deliberately configured (`CORS_ALLOWED_ORIGINS`). Dev defaults cover
`http://localhost:3000` and `http://localhost:5173`. The CORS filter runs *ahead* of the auth filter so
a preflight (an unauthenticated `OPTIONS` with no bearer) is answered on its own terms instead of
becoming a 401 the browser would report as an opaque CORS failure.

## Configuration

| Property | Default | |
|---|---|---|
| `aulara.security.jwt.expiry-hours` | `1` | Tenant access token life (`JWT_EXPIRY_HOURS`). |
| `aulara.security.refresh.ttl-days` | `30` | Refresh token life. |
| `aulara.security.refresh.max-devices` | `5` | Live families per user. |
| `aulara.security.refresh.purge-grace-days` | `7` | Delay before deleting expired rows. |
| `aulara.cors.allowed-origins` | dev localhost | **Empty means no origin allowed.** |

Platform-admin tokens (organization-service) are **out of scope** for v2 — they have no refresh path,
so they keep a 24h life under their own `PLATFORM_JWT_EXPIRY_HOURS`. They deliberately no longer share
`JWT_EXPIRY_HOURS` with tenant tokens: one variable driving both lifetimes meant a change intended for
one surface would silently alter the other, including reverting the 1h tenant window.
