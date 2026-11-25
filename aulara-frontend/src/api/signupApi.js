import { api } from './client';

/**
 * SignupController (organization-service, `/api/signup`): a school asks to join. Open: no token is sent, the gateway strips identity headers and throttles by IP. The
 * person who registers becomes the school's OWNER. The school does not exist yet: it is created pending, the owner confirms their email, and (when the platform has
 * approval switched on, as here) it then waits for the platform operator to accept or refuse it — the operator's side is `platformConsoleApi` (`signupQueue`,
 * `verifySignup`, `approveSignup`, `rejectSignup`). Each function is named exactly like the Java controller method.
 *
 *   signup  POST /api/signup         → 202 { status: 'pending_verification', slug }
 *   verify  POST /api/signup/verify  → 200 { status: 'pending_review' | 'trialing', slug }   (pending_review when approval is on)
 *   resend  POST /api/signup/resend  → 202 { status: 'pending_verification', slug } for ANY slug (it never says whether one exists)
 *
 * What the screens branch on (`ApiError.code` / `status`):
 *   400 with `fieldErrors`  a field breaks its rule (slug 3–50, name ≤ 120, email, password 8–100, a blank field…); 400 "slug…" the slug is malformed or reserved;
 *                           400 "invalid timezone"
 *   400 `disposable_email`  a throw-away email domain
 *   409 `slug_taken`        the address is already in use
 *   400 `verification_expired`  the link is unknown, used, expired or its school is no longer waiting (verify)
 *   502 `owner_provisioning_failed`  the owner account could not be created; nothing was kept, try again
 *   429 (plain, no code)    the gateway's limit: 10 requests an hour per IP, ONE budget shared by signup, verify, resend AND forgot / reset password — every request
 *                           counts, successful or not, and there is no Retry-After
 */

/**
 * @typedef {Object} SignupRequest
 * @property {string} orgName                     not blank, at most 120
 * @property {string} slug                        3–50 characters; the server lowercases and trims it
 * @property {string} timezone                    an IANA zone id that exists
 * @property {string} ownerName                   not blank, at most 120
 * @property {string} ownerEmail                  an email, at most 255
 * @property {string} ownerPassword               8–100 characters
 */

/** @typedef {{ token: string }} VerifySignupRequest */

/** @typedef {{ slug: string }} ResendVerificationRequest */

/**
 * @typedef {Object} SignupResponse
 * @property {'pending_verification'|'pending_review'|'trialing'} status
 * @property {string} slug
 */

export const signupApi = {
  /**
   * @param {SignupRequest} request
   * @returns {Promise<SignupResponse>}
   */
  signup: (request) => api.post('/api/signup', { json: request, auth: false }),

  /**
   * Redeems the token from the emailed link; the token works once.
   * @param {string} token
   * @returns {Promise<SignupResponse>}
   */
  verify: (token) => api.post('/api/signup/verify', { json: { token }, auth: false }),

  /**
   * A fresh link for a school that is still waiting for its email to be confirmed.
   * @param {string} slug
   * @returns {Promise<SignupResponse>}
   */
  resend: (slug) => api.post('/api/signup/resend', { json: { slug }, auth: false }),
};
