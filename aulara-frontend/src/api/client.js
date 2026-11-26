/**
 * The one door to the Aulara backend. Components and hooks never call fetch(): they use the controller modules in src/api/,
 * which all go through `request()` here. That keeps the backend's conventions in one place:
 *
 *   • the base URL (VITE_API_BASE_URL — the API gateway, default http://localhost:8080); every path is `/api/**`;
 *   • the bearer token on every call except the OPEN paths (`isOpenPath`), and what happens when it stops working (401);
 *   • the error envelope `{ timestamp, status, message, path, code, fieldErrors[] }` → `ApiError`, with the machine-readable
 *     `code` values the backend sends (`ERROR_CODES`) and a getter for each case the UI reacts to;
 *   • the `Idempotency-Key` header on the two routes that honor it, and a short backoff on 503;
 *   • one behaviour for network failures and aborted requests.
 */
import { utcStamps } from '@/utils/serverTime';
export const API_BASE = (import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080').replace(/\/$/, '');

/**
 * The `code` values of the error envelope, exactly as the backend sends them (`AuthErrorCode`, `WriteRejectionCode`,
 * `SignupException`, `GlobalExceptionHandler`s). `code` is null on every other error.
 */
export const ERROR_CODES = Object.freeze({
  // 401 — AuthErrorCode: the refresh token cannot be used any more, so the session is over.
  refresh_invalid: 'refresh_invalid',
  refresh_expired: 'refresh_expired',
  refresh_reused: 'refresh_reused',
  refresh_revoked: 'refresh_revoked',
  // 403 — the center's trial lapsed or an invoice is unpaid (PAST_DUE); the owner can still sign in to settle it.
  subscription_locked: 'subscription_locked',
  // 409 — a teacher or a room is double-booked; the body adds resource, resourceId, conflictingSessionId, conflictStart, conflictEnd.
  schedule_conflict: 'schedule_conflict',
  // 409 — WriteRejectionCode: a write refused for a reason a client can act on (offline replay, attendance).
  duplicate_operation: 'duplicate_operation',
  version_conflict: 'version_conflict',
  occurred_at_invalid: 'occurred_at_invalid',
  op_expired: 'op_expired',
  session_locked: 'session_locked',
  roster_mismatch: 'roster_mismatch',
  subscription_inactive: 'subscription_inactive',
  // 422 — the center reached its plan's student or teacher limit (the message says "N of M").
  upgrade_required: 'upgrade_required',
  // signup and platform console
  slug_taken: 'slug_taken', // 409
  not_pending: 'not_pending', // 409
  no_owner: 'no_owner', // 409
  disposable_email: 'disposable_email', // 400
  verification_expired: 'verification_expired', // 400
  owner_provisioning_failed: 'owner_provisioning_failed', // 502
});

/** `AuthErrorCode` values: a 401 carrying one of them means the session is over (send the person to sign in). */
export const AUTH_ERROR_CODES = Object.freeze(['refresh_invalid', 'refresh_expired', 'refresh_reused', 'refresh_revoked']);

/** `WriteRejectionCode` values (409): the change was refused for a known reason — park it, refresh, let the person decide. */
export const WRITE_REJECTION_CODES = Object.freeze([
  'duplicate_operation',
  'version_conflict',
  'occurred_at_invalid',
  'op_expired',
  'session_locked',
  'roster_mismatch',
  'subscription_inactive',
]);

/**
 * A failed API call, shaped like the backend's `ApiError` record: `timestamp`, `status`, `message`, `path`, `code`,
 * `fieldErrors[{ field, message }]`. `status` 0 means the server could not be reached at all. `message` is what a person reads
 * (the backend's own sentence, except for technical ones — see `plainMessage`); the backend's text stays on `detail`. `body` is
 * the whole parsed answer (the schedule-conflict answer carries more than the envelope).
 */
export class ApiError extends Error {
  constructor(status, message, { code = null, fieldErrors = [], path = null, detail = null, timestamp = null, body = null, retryAfterSeconds = null } = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
    this.path = path;
    this.timestamp = timestamp;
    this.detail = detail ?? message;
    this.body = body;
    this.retryAfterSeconds = retryAfterSeconds;
  }

  get isNetwork() {
    return this.status === 0;
  }

  get isUnauthorized() {
    return this.status === 401;
  }

  /** 401 with an `AuthErrorCode`: the refresh token is dead, so the session is over. */
  get isSessionOver() {
    return this.status === 401 && AUTH_ERROR_CODES.includes(this.code);
  }

  get isForbidden() {
    return this.status === 403;
  }

  /** 403 `subscription_locked`: the center's trial lapsed (PAST_DUE). A billing message, not an error. */
  get isSubscriptionLocked() {
    return this.status === 403 && this.code === ERROR_CODES.subscription_locked;
  }

  /** 404: not found, another center's data, a wrong role — or "no plan yet" on `GET /api/subscriptions/student/{id}`. */
  get isNotFound() {
    return this.status === 404;
  }

  get isConflict() {
    return this.status === 409;
  }

  /** 409 `schedule_conflict` — see `scheduleConflict` for what clashed. */
  get isScheduleConflict() {
    return this.status === 409 && this.code === ERROR_CODES.schedule_conflict;
  }

  /** `ScheduleConflictResponse`'s extra fields: `{ resource: 'TEACHER' | 'ROOM', resourceId, conflictingSessionId, conflictStart, conflictEnd }`. */
  get scheduleConflict() {
    if (!this.isScheduleConflict || !this.body) return null;
    const { resource, resourceId, conflictingSessionId, conflictStart, conflictEnd } = this.body;
    return { resource, resourceId, conflictingSessionId, conflictStart, conflictEnd };
  }

  /** 409 with a `WriteRejectionCode`. */
  get isWriteRejected() {
    return this.status === 409 && WRITE_REJECTION_CODES.includes(this.code);
  }

  /** 413: an upload (import file, image) is larger than the server accepts. */
  get isTooLarge() {
    return this.status === 413;
  }

  /** 422 `upgrade_required`: the center hit its plan's student/teacher limit; the owner can upgrade. */
  get isUpgradeRequired() {
    return this.status === 422 && this.code === ERROR_CODES.upgrade_required;
  }

  /**
   * The plan limit behind a 422 `upgrade_required`: `{ current, allowed, resource: 'students' | 'teachers' }`, read from the backend's
   * sentence ("upgrade_required: 3 of 3 active teachers used; …"), or null when it is not one.
   */
  get upgradeLimit() {
    if (!this.isUpgradeRequired) return null;
    const found = /(\d+) of (\d+) active (\w+)/.exec(this.detail ?? '');
    return found ? { current: Number(found[1]), allowed: Number(found[2]), resource: found[3] } : null;
  }

  /** The capability a 403 names ("Access denied; requires capability RECORD_PAYMENT"), as a list; empty when it names none. */
  get requiredCapabilities() {
    if (this.status !== 403) return [];
    const found = /requires capability ([A-Z_]+)/.exec(this.detail ?? '');
    return found ? [found[1]] : [];
  }

  /** 429: too many login / refresh / signup attempts. */
  get isRateLimited() {
    return this.status === 429;
  }

  /** 503: a service is briefly down. The client already retried a safe request a few times. */
  get isUnavailable() {
    return this.status === 503;
  }

  /** The message for a field ("email"), if the backend rejected that field (400 with `fieldErrors`). */
  fieldMessage(field) {
    return this.fieldErrors.find((entry) => entry.field === field)?.message ?? '';
  }
}

const session = { token: null, refresher: null, capabilityRefresher: null };
const expiredListeners = new Set();

/**
 * The language layer hands the client its translator so the sentence a person reads for a failed call is in their language.
 * Until it does (and in tests) the English wording below is used.
 */
let t = (key, fallback) => fallback;
export function setErrorTranslator(translator) {
  t = translator ?? ((key, fallback) => fallback);
}

/**
 * What a person reads for a failed call. The backend's own sentence is kept whenever it is a rule or a validation message
 * written to be shown ("A subject with code X already exists", "email is required", "3 of 3 students"). Only the technical
 * ones — a role list or a capability identifier, a missing identity, "ImportJob not found with id: 12", a rate limit, an upload
 * too large, a service that is down — are replaced by a plain explanation. The original text stays on `ApiError.detail`.
 */
function plainMessage(status, original, code) {
  const text = original ?? '';
  if (code === ERROR_CODES.owner_provisioning_failed) {
    return t('error.provisioning', 'We could not finish setting up the center. Please try again in a few minutes.');
  }
  if (status === 403 && /^(Access denied; requires|No trusted identity|No tenant context|You are not authorized to access)|role=(STUDENT|PARENT)/.test(text)) {
    return t('error.forbidden', 'You are not allowed to do this. If you need it, ask your school administrator.');
  }
  if (status === 404 && /not found with id/i.test(text)) {
    return t('error.notFound', 'We could not find what you asked for. It may have been removed.');
  }
  if (status === 413) return t('error.tooLarge', 'That file is too large. Choose a smaller one.');
  if (status === 429) return t('error.tooMany', 'Too many attempts. Please wait a moment and try again.');
  if (status === 503) return t('error.unavailable', 'The service is busy for a moment. Please try again.');
  if (status >= 500) return t('error.server', 'The server had a problem. Please try again.');
  return text;
}

/** The auth layer calls this on login / refresh / logout. */
export function setAuthToken(token) {
  session.token = token ?? null;
}

/**
 * The auth layer registers how to get a new access token (`async () => token | null`). When an authenticated call comes back
 * 401 the client asks for one (never two at once — a second refresh with the same refresh token looks like theft to the
 * server), retries the call once, and only if that fails does it report the session as expired. The refresher resolves with
 * null when the session is over; it THROWS when it could not tell (network down, server busy), in which case the original 401
 * is reported and the session is kept.
 */
export function setTokenRefresher(refresher) {
  session.refresher = refresher ?? null;
}

/**
 * The auth layer registers how to react to a 403 that is about a capability: `async (needed: string[]) => boolean`. It answers true
 * only when the person's own profile (`/api/users/me`) already lists one of the `needed` capabilities and it renewed the access
 * token — the token the server checks may still be the one issued before the grant. The client then repeats the call ONCE with the
 * new token. A call is never refreshed or repeated more than once, and a 403 that still stands is reported as it is.
 */
export function setCapabilityRefresher(refresher) {
  session.capabilityRefresher = refresher ?? null;
}

/**
 * Subscribe to "the session is over" (an authenticated call came back 401 and could not be renewed, or the refresh token is
 * dead). The auth layer uses it to sign the user out and send them to the login page; the callback receives the ApiError.
 * Returns an unsubscribe function.
 */
export function onSessionExpired(listener) {
  expiredListeners.add(listener);
  return () => expiredListeners.delete(listener);
}

/**
 * The paths that need no token (the gateway's open paths): login, refresh, forgot/reset password, the signup funnel, the
 * platform login, and every GET under /api/public. Everything else carries `Authorization: Bearer <token>`.
 */
const OPEN_POSTS = new Set(['/api/users/login', '/api/users/refresh', '/api/users/forgot-password', '/api/users/reset-password', '/api/signup', '/api/signup/verify', '/api/signup/resend', '/api/platform/login']);
export function isOpenPath(method, path) {
  const clean = path.split('?')[0].replace(/\/$/, '');
  return (method === 'POST' && OPEN_POSTS.has(clean)) || (method === 'GET' && (clean === '/api/public' || clean.startsWith('/api/public/')));
}

/** The two routes that honor an `Idempotency-Key` (a retry never double-records): POST /api/payments and POST /api/sessions/{id}/attendance/submit. */
function honorsIdempotencyKey(method, path) {
  if (method !== 'POST') return false;
  const clean = path.split('?')[0].replace(/\/$/, '');
  return clean === '/api/payments' || /^\/api\/sessions\/[^/]+\/attendance\/submit$/.test(clean);
}

function buildUrl(path, query) {
  // The base argument makes a RELATIVE API_BASE work (the container build uses an empty base so the SPA
  // calls /api on its own origin behind nginx). With an absolute API_BASE it is ignored — unchanged.
  const url = new URL(`${API_BASE}${path}`, window.location.origin);
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== '') url.searchParams.set(key, value);
  }
  return url;
}

async function toApiError(response) {
  let body = null;
  try {
    body = await response.json();
  } catch {
    /* a proxy or gateway error page — not our envelope */
  }
  const fallback = response.status >= 500 ? 'The server had a problem. Please try again.' : `Request failed (${response.status}).`;
  const original = body?.message || fallback;
  const code = body?.code ?? null;
  const retryAfter = Number(response.headers.get('Retry-After'));
  return new ApiError(response.status, plainMessage(response.status, original, code), {
    detail: original,
    code,
    fieldErrors: body?.fieldErrors ?? [],
    path: body?.path ?? null,
    timestamp: body?.timestamp ?? null,
    body,
    retryAfterSeconds: Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter : null,
  });
}

/** 503 means a service is briefly down: a request that is safe to repeat is retried twice, after 0.5 s and 1.5 s. */
const BACKOFF_MS = [500, 1500];

function pause(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new DOMException('Aborted', 'AbortError'));
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      reject(new DOMException('Aborted', 'AbortError'));
    };
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

let refreshing = null;
/** One refresh at a time, shared by every call that hit a 401 at the same moment. */
function refreshOnce() {
  if (!refreshing) {
    refreshing = Promise.resolve()
      .then(() => session.refresher())
      .finally(() => {
        refreshing = null;
      });
  }
  return refreshing;
}

function reportSessionOver(error) {
  expiredListeners.forEach((listener) => listener(error));
}

/**
 * @param {string} method
 * @param {string} path       e.g. '/api/public/schools'
 * @param {object} [options]
 * @param {object} [options.query]   query-string params (empty values are dropped)
 * @param {*}      [options.json]    request body, sent as JSON
 * @param {FormData} [options.form]  request body, sent as multipart (uploads)
 * @param {AbortSignal} [options.signal]
 * @param {object} [options.headers]  extra request headers (e.g. `Idempotency-Key`)
 * @param {boolean} [options.auth]  send the bearer token. Default: yes, except on the open paths, which never carry it
 * @param {string|string[]} [options.capability]  the capability (or any of several) this call needs, for routes whose 403 sentence does not
 *        name it (attendance, a student's plan): used only to decide whether one early token refresh may fix a 403
 * @param {boolean} [options.rawStamps=false]  keep the answer exactly as the server sent it (the data export): by default its UTC timestamps are marked as UTC
 * @param {boolean} [options.expectUnauthorized=false]  a 401 from THIS call is an ordinary answer (a wrong current
 *        password, say), not proof the session ended: it is thrown as an ApiError with no refresh and no sign-out
 * @returns the parsed JSON body (null for 204)
 */
export async function request(method, path, options = {}) {
  const { query, json, form, signal, retried = false, expectUnauthorized = false, headers: extraHeaders } = options;
  const sendToken = (options.auth ?? true) && !isOpenPath(method, path);
  const headers = { Accept: 'application/json', ...extraHeaders };
  if (sendToken && session.token) headers.Authorization = `Bearer ${session.token}`;
  // One key per call, kept across the retries below, so a repeated request is recognised by the server as the same one.
  if (!headers['Idempotency-Key'] && honorsIdempotencyKey(method, path)) headers['Idempotency-Key'] = crypto.randomUUID();
  let body;
  if (json !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(json);
  } else if (form) {
    body = form; // the browser sets the multipart boundary
  }
  const repeatable = method === 'GET' || method === 'HEAD' || Boolean(headers['Idempotency-Key']);

  let response;
  for (let attempt = 0; ; attempt++) {
    try {
      response = await fetch(buildUrl(path, query), { method, headers, body, signal });
    } catch (error) {
      if (error?.name === 'AbortError') throw error;
      throw new ApiError(0, t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.'));
    }
    if (response.status === 503 && repeatable && attempt < BACKOFF_MS.length) {
      await pause(BACKOFF_MS[attempt], signal);
      continue;
    }
    break;
  }

  if (!response.ok) {
    const error = await toApiError(response);
    if (error.status === 401 && sendToken && session.token && !expectUnauthorized) {
      // A dead refresh token ends the session at once; anything else may just be an expired access token.
      if (error.isSessionOver) {
        reportSessionOver(error);
        throw error;
      }
      if (!retried && session.refresher) {
        let fresh = null;
        try {
          fresh = await refreshOnce();
        } catch {
          throw error; // the refresh could not be attempted (offline, server busy): report this 401, keep the session
        }
        if (fresh) return request(method, path, { ...options, retried: true });
      }
      reportSessionOver(error);
    }
    if (error.status === 403 && !retried && session.capabilityRefresher && !error.isSubscriptionLocked) {
      const named = error.requiredCapabilities;
      const needed = named.length ? named : [].concat(options.capability ?? []);
      if (needed.length) {
        let renewed = false;
        try {
          renewed = await session.capabilityRefresher(needed);
        } catch {
          renewed = false;
        }
        if (renewed) return request(method, path, { ...options, retried: true });
      }
    }
    throw error;
  }
  if (response.status === 204) return null;
  const text = await response.text();
  if (!text) return null;
  const data = JSON.parse(text);
  // Every server-set timestamp is UTC without an offset: marked as UTC here, once (see utils/serverTime.js). `rawStamps` is for a bundle that must stay exactly as the server sent it.
  return options.rawStamps ? data : utcStamps(data);
}

export const api = {
  get: (path, options) => request('GET', path, options),
  post: (path, options) => request('POST', path, options),
  put: (path, options) => request('PUT', path, options),
  patch: (path, options) => request('PATCH', path, options),
  delete: (path, options) => request('DELETE', path, options),
};
