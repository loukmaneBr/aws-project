import { api } from './client';

/**
 * PlatformOrganizationController (organization-service, `/api/platform/organizations`): the platform operator creating and moving schools through their life. Every
 * route needs the platform token. Each function is named exactly like the Java controller method.
 *
 *   provisionOwner   POST  /api/platform/organizations/{id}/owner             → 201 { userId, email, organizationSlug }
 *   confirmOffboard  POST  /api/platform/organizations/{id}/offboard/confirm  → 204 (archives: instant lockout; IRREVERSIBLE)
 *   purge            POST  /api/platform/organizations/{id}/purge             → 200 { <table>: <rows removed> } (erases an ARCHIVED school everywhere; IRREVERSIBLE)
 *   create           POST  /api/platform/organizations                        → 201 OrganizationResponse
 *   updateStatus     PATCH /api/platform/organizations/{id}/status            → OrganizationResponse
 *   list             GET   /api/platform/organizations?status                 → OrganizationResponse[]
 *   get              GET   /api/platform/organizations/{id}                   → OrganizationResponse
 *
 * `list` and `get` are not called by a screen: the console reads schools through `platformConsoleApi.search` (the paged, filtered, sorted superset of `list`) and
 * `platformConsoleApi.overview` (which carries the same `OrganizationResponse` under `organization`, `get` returns nothing more).
 */

/**
 * @typedef {Object} CreateOrganizationRequest
 * @property {string} slug                        3–50 characters, lowercase letters, digits and hyphens, not reserved, not taken (409 `slug_taken`)
 * @property {string} name
 * @property {string} timezone                    an IANA zone id
 * @property {string} [defaultBranchName]         "Main" when blank
 */

/**
 * @typedef {Object} ProvisionSchoolOwnerRequest
 * @property {string} name                        at most 255
 * @property {string} email
 * @property {string} password                    8–128 characters
 */

/**
 * The new owner (the password is never echoed). Able to sign in at once — the operator vouches for the person, so there is no email step.
 * @typedef {Object} OwnerProvisionedResponse
 * @property {number} userId
 * @property {string} email
 * @property {string} organizationSlug
 */

/** @typedef {'PENDING_VERIFICATION'|'TRIAL'|'ACTIVE'|'PAST_DUE'|'SUSPENDED'|'ARCHIVED'} OrganizationStatus */

export const platformOrganizationApi = {
  /**
   * Gives a school the platform created its first, active OWNER.
   * @param {number} id
   * @param {ProvisionSchoolOwnerRequest} request
   * @returns {Promise<OwnerProvisionedResponse>}
   */
  provisionOwner: (id, request) => api.post(`/api/platform/organizations/${id}/owner`, { json: request }),

  /**
   * Dual control: the platform archives a school whose OWNER asked to leave (the owner's own request, `tenantOrganizationApi.offboard`, comes first). Access is cut at once.
   * @param {number} id
   * @returns {Promise<null>}
   */
  confirmOffboard: (id) => api.post(`/api/platform/organizations/${id}/offboard/confirm`),

  /**
   * Erases an ARCHIVED school across every service now (the nightly job does it by itself once the retention window ends). Answers how many rows went from each table.
   * @param {number} id
   * @returns {Promise<Object<string, number>>}
   */
  purge: (id) => api.post(`/api/platform/organizations/${id}/purge`),

  /**
   * @param {CreateOrganizationRequest} request
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  create: ({ slug, name, timezone, defaultBranchName }) => api.post('/api/platform/organizations', { json: { slug, name, timezone, defaultBranchName: defaultBranchName || undefined } }),

  /**
   * ACTIVE, TRIAL, SUSPENDED or PAST_DUE. ARCHIVED is reached only through offboarding (a 400 otherwise), and a PENDING_VERIFICATION school moves only through its signup.
   * @param {number} id
   * @param {OrganizationStatus} status
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  updateStatus: (id, status) => api.patch(`/api/platform/organizations/${id}/status`, { json: { status } }),

  /**
   * @param {{ status?: OrganizationStatus, signal?: AbortSignal }} [options]
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse[]>}
   */
  list: ({ status, signal } = {}) => api.get('/api/platform/organizations', { query: { status }, signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/platform/organizations/${id}`, { signal }),
};
