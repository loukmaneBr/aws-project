import { api } from './client';

/**
 * PlatformConsoleController (organization-service, `/api/platform`): the platform operator's console — find and inspect schools, edit their profile and branding on the
 * owner's behalf, control their slug and directory presence, review signups, and read the platform's statistics and audit trail. Every route needs the platform token
 * (`PLATFORM_ADMIN`; a school token is refused) and every change is recorded in the platform audit. Each function is named exactly like the Java controller method.
 *
 *   search        GET    /api/platform/organizations/search                  q, status, band, listed, blocked, review, page, size, sort
 *   overview      GET    /api/platform/organizations/{id}/overview           everything for one school's screen
 *   usage         GET    /api/platform/organizations/{id}/usage
 *   lifecycle     GET    /api/platform/organizations/{id}/lifecycle
 *   update        PATCH  /api/platform/organizations/{id}                    name, timezone, public profile, branding
 *   changeSlug    PATCH  /api/platform/organizations/{id}/slug
 *   directory     PATCH  /api/platform/organizations/{id}/directory          block (reason) / feature
 *   replaceLogo   PUT    /api/platform/organizations/{id}/logo               multipart `file`
 *   removeLogo    DELETE /api/platform/organizations/{id}/logo
 *   replaceCover  PUT    /api/platform/organizations/{id}/cover              multipart `file`
 *   removeCover   DELETE /api/platform/organizations/{id}/cover
 *   addPhoto      POST   /api/platform/organizations/{id}/gallery            multipart `file` → 201
 *   removePhoto   DELETE /api/platform/organizations/{id}/gallery/{file}
 *   signupQueue   GET    /api/platform/signups                               state: AWAITING_REVIEW (default) | UNVERIFIED | ALL
 *   verifySignup  POST   /api/platform/signups/{id}/verify                   the platform vouches for the owner's email
 *   approveSignup POST   /api/platform/signups/{id}/approve                  optional note
 *   rejectSignup  POST   /api/platform/signups/{id}/reject                   reason; removes the school and its owner (204)
 *   stats         GET    /api/platform/stats
 *   growth        GET    /api/platform/stats/growth                          months (default 12)
 *   audit         GET    /api/platform/audit                                 organizationId, action, from, to, page, size
 *
 * `usage` and `lifecycle` are not called by a screen: `overview` answers both (its `usage` and `lifecycle`) in the same call that fills the school's tabs, so a second call would
 * only repeat it.
 */

/**
 * The console's paged envelope (`PlatformConsoleDtos.PageResponse`): `page` starts at 0.
 * @template T
 * @typedef {import('./types').PageResponse<T>} PageResponse
 */

/**
 * One row of the schools list. Money-free: only the plan band and counts.
 * @typedef {Object} SchoolRow
 * @property {number} id
 * @property {string} slug
 * @property {string} name
 * @property {string} timezone
 * @property {import('./platformOrganizationApi').OrganizationStatus} status
 * @property {string} [city]
 * @property {string} [country]
 * @property {boolean} publicListed
 * @property {boolean} directoryBlocked
 * @property {boolean} directoryFeatured
 * @property {'NONE'|'PENDING'|'APPROVED'|'REJECTED'} signupReview
 * @property {string} [bandCode]
 * @property {string} [subscriptionStatus]
 * @property {'MONTHLY'|'ANNUAL'} [billingInterval]
 * @property {string} [trialEndsAt]               `yyyy-MM-dd`
 * @property {number} studentsUsed
 * @property {number} [studentsAllowed]
 * @property {number} [teachersAllowed]
 * @property {number} [teachersUsed]              null when user-service could not be asked
 * @property {number} [usersTotal]
 * @property {string} createdAt
 */

/**
 * A school's usage against its plan limits.
 * @typedef {Object} Usage
 * @property {string} [bandCode]
 * @property {number} studentsUsed
 * @property {number} [studentsAllowed]
 * @property {number} [teachersUsed]
 * @property {number} [teachersAllowed]
 * @property {number} [usersTotal]
 * @property {number} [parents]
 * @property {number} [staff]
 */

/**
 * @typedef {Object} OwnerInfo
 * @property {number} userId
 * @property {string} name
 * @property {string} email
 * @property {boolean} active
 */

/**
 * @typedef {Object} SlugChangeRow
 * @property {string} oldSlug
 * @property {string} newSlug
 * @property {string} changedAt
 * @property {string} changedBy
 */

/**
 * Where a school is in its life. `lastExportAt` is only a timestamp (null = the owner never exported), so support can tell whether a school about to be purged took its data.
 * @typedef {Object} Lifecycle
 * @property {import('./platformOrganizationApi').OrganizationStatus} status
 * @property {string} createdAt
 * @property {'NONE'|'PENDING'|'APPROVED'|'REJECTED'} signupReview
 * @property {string} [signupEmailVerifiedAt]
 * @property {string} [signupReviewedAt]
 * @property {string} [signupReviewNote]
 * @property {string} [offboardRequestedAt]
 * @property {string} [archivedAt]
 * @property {string} [purgeEligibleAt]
 * @property {string} [subscriptionStatus]
 * @property {string} [lastExportAt]
 */

/**
 * @typedef {Object} AuditRow
 * @property {number} id
 * @property {string} occurredAt
 * @property {string} actor
 * @property {string} action
 * @property {number} [organizationId]
 * @property {string} [organizationSlug]
 * @property {string} summary
 */

/**
 * Everything the operator needs on one screen.
 * @typedef {Object} SchoolOverview
 * @property {import('./tenantOrganizationApi').OrganizationResponse} organization
 * @property {import('./tenantOrganizationApi').SaasSubscriptionResponse} subscription
 * @property {Usage} usage
 * @property {OwnerInfo} [owner]
 * @property {Lifecycle} lifecycle
 * @property {SlugChangeRow[]} slugHistory
 * @property {AuditRow[]} recentActivity
 */

/**
 * One entry of the signup review queue.
 * @typedef {Object} SignupRow
 * @property {number} organizationId
 * @property {string} slug
 * @property {string} name
 * @property {string} timezone
 * @property {string} ownerEmail
 * @property {'AWAITING_REVIEW'|'UNVERIFIED'|'LIVE'|string} state   LIVE: the school went live (with the platform's approval switched off, `verifySignup` does it)
 * @property {string} createdAt
 * @property {string} [emailVerifiedAt]
 */

/**
 * @typedef {Object} Alert
 * @property {string} kind
 * @property {string} severity
 * @property {number} [organizationId]
 * @property {string} [slug]
 * @property {string} message
 * @property {string} [since]                     `yyyy-MM-dd`
 */

/**
 * @typedef {Object} GrowthPoint
 * @property {string} month                       `yyyy-MM`
 * @property {number} newSchools
 * @property {number} totalSchools
 */

/**
 * The global dashboard.
 * @typedef {Object} PlatformStats
 * @property {number} schools
 * @property {Object<string, number>} schoolsByStatus
 * @property {Object<string, number>} schoolsByBand
 * @property {number} pendingReview
 * @property {number} unverifiedSignups
 * @property {number} offboardingRequests
 * @property {number} studentsTotal
 * @property {number} [teachersTotal]
 * @property {number} [usersTotal]
 * @property {number} monthlyRecurringRevenue
 * @property {string} [currency]
 * @property {Alert[]} alerts
 */

/**
 * Only the fields sent change; for the text fields a blank string clears.
 * @typedef {Object} DirectoryControlRequest
 * @property {boolean} [blocked]                  hide the school from the public directory (a `reason` is then mandatory); the owner's own listing choice is never touched
 * @property {string} [reason]                    at most 255
 * @property {boolean} [featured]                 list it first
 */

const fileForm = (file) => {
  const form = new FormData();
  form.append('file', file);
  return form;
};

export const platformConsoleApi = {
  /**
   * One page of schools, answered by the server. `sort` is "field,dir" (name | slug | createdAt | status).
   * @param {{ q?: string, status?: string, band?: string, listed?: boolean, blocked?: boolean, review?: string, page?: number, size?: number, sort?: string }} [filter]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PageResponse<SchoolRow>>}
   */
  search: ({ q, status, band, listed, blocked, review, page = 0, size = 20, sort } = {}, { signal } = {}) =>
    api.get('/api/platform/organizations/search', { query: { q, status, band, listed, blocked, review, page, size, sort }, signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SchoolOverview>}
   */
  overview: (id, { signal } = {}) => api.get(`/api/platform/organizations/${id}/overview`, { signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<Usage>}
   */
  usage: (id, { signal } = {}) => api.get(`/api/platform/organizations/${id}/usage`, { signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<Lifecycle>}
   */
  lifecycle: (id, { signal } = {}) => api.get(`/api/platform/organizations/${id}/lifecycle`, { signal }),

  /**
   * Name, timezone, public profile and branding, on the owner's behalf — only the fields sent change.
   * @param {number} id
   * @param {import('./tenantOrganizationApi').UpdateOrganizationRequest} request
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  update: (id, request) => api.patch(`/api/platform/organizations/${id}`, { json: request }),

  /**
   * Gives the school a new slug (its public identity and the sign-in selector); the old one is kept in `slugHistory`. A taken or malformed slug is a 409 / 400.
   * @param {number} id
   * @param {string} slug                         at most 50
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  changeSlug: (id, slug) => api.patch(`/api/platform/organizations/${id}/slug`, { json: { slug } }),

  /**
   * @param {number} id
   * @param {DirectoryControlRequest} request
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  directory: (id, request) => api.patch(`/api/platform/organizations/${id}/directory`, { json: request }),

  /**
   * @param {number} id
   * @param {File} file                           JPEG, PNG or WebP, up to 1 MB
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  replaceLogo: (id, file) => api.put(`/api/platform/organizations/${id}/logo`, { form: fileForm(file) }),

  /** @param {number} id @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>} */
  removeLogo: (id) => api.delete(`/api/platform/organizations/${id}/logo`),

  /**
   * @param {number} id
   * @param {File} file                           JPEG, PNG or WebP, up to 5 MB
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  replaceCover: (id, file) => api.put(`/api/platform/organizations/${id}/cover`, { form: fileForm(file) }),

  /** @param {number} id @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>} */
  removeCover: (id) => api.delete(`/api/platform/organizations/${id}/cover`),

  /**
   * @param {number} id
   * @param {File} file                           JPEG, PNG or WebP, up to 5 MB; a full gallery is a 409
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  addPhoto: (id, file) => api.post(`/api/platform/organizations/${id}/gallery`, { form: fileForm(file) }),

  /**
   * @param {number} id
   * @param {string} file                         the `file` name of a `GalleryPhoto`
   * @returns {Promise<import('./tenantOrganizationApi').OrganizationResponse>}
   */
  removePhoto: (id, file) => api.delete(`/api/platform/organizations/${id}/gallery/${encodeURIComponent(file)}`),

  /**
   * The review queue. `state`: AWAITING_REVIEW (default), UNVERIFIED (email not confirmed yet) or ALL; anything else is a 400.
   * @param {string} [state]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SignupRow[]>}
   */
  signupQueue: (state, { signal } = {}) => api.get('/api/platform/signups', { query: { state }, signal }),

  /**
   * Support tool: the platform vouches for the owner's email when the link never arrived. With the platform's approval switched OFF this ACTIVATES the school (a live
   * trial); with it ON the school then waits for `approveSignup` / `rejectSignup`.
   * @param {number} id                           the school's `organizationId`
   * @returns {Promise<SignupRow>}
   */
  verifySignup: (id) => api.post(`/api/platform/signups/${id}/verify`),

  /**
   * @param {number} id
   * @param {string} [note]                       at most 500
   * @returns {Promise<SignupRow>}
   */
  approveSignup: (id, note) => api.post(`/api/platform/signups/${id}/approve`, { json: { note: note || undefined } }),

  /**
   * Refuses a school that has not gone live: the school and its owner account are removed. A school already live is a 409.
   * @param {number} id
   * @param {string} reason                       not blank, at most 500
   * @returns {Promise<null>}
   */
  rejectSignup: (id, reason) => api.post(`/api/platform/signups/${id}/reject`, { json: { reason } }),

  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PlatformStats>}
   */
  stats: ({ signal } = {}) => api.get('/api/platform/stats', { signal }),

  /**
   * @param {number} [months]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<GrowthPoint[]>}
   */
  growth: (months = 12, { signal } = {}) => api.get('/api/platform/stats/growth', { query: { months }, signal }),

  /**
   * The platform's own audit trail (every operator change). `from` and `to` are `yyyy-MM-dd`.
   * @param {{ organizationId?: number, action?: string, from?: string, to?: string, page?: number, size?: number }} [filter]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PageResponse<AuditRow>>}
   */
  audit: ({ organizationId, action, from, to, page = 0, size = 25 } = {}, { signal } = {}) =>
    api.get('/api/platform/audit', { query: { organizationId, action, from, to, page, size }, signal }),
};
