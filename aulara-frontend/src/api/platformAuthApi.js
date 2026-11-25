import { api } from './client';

/**
 * PlatformAuthController (organization-service, `/api/platform`): how the platform operator (the Super Admin console) signs in. It is the one OPEN platform route:
 * no token is sent, and it shares the gateway's login limit (10 a minute per IP). The operator is a single bootstrap account, not a school user: the token is a
 * `PLATFORM_ADMIN` token for every `/api/platform/**` route (no school account can use them), it lasts 24 hours, and there is NO refresh token — when it stops
 * working (a 401) the session is over and the operator goes back to the platform sign-in (`/login?school=platform`). The function is named exactly like the Java method.
 *
 *   login  POST /api/platform/login   → { token }; wrong credentials 401
 */

/**
 * @typedef {Object} PlatformLoginRequest
 * @property {string} email
 * @property {string} password
 */

/**
 * A minted platform-admin bearer token.
 * @typedef {Object} PlatformAuthResponse
 * @property {string} token
 */

export const platformAuthApi = {
  /**
   * @param {PlatformLoginRequest} request
   * @returns {Promise<PlatformAuthResponse>}
   */
  login: ({ email, password }) => api.post('/api/platform/login', { json: { email, password }, auth: false }),
};
