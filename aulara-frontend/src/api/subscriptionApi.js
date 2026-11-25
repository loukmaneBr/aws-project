import { api } from './client';

/**
 * SubscriptionController (subscription-service, `/api/subscriptions`): a student's plan for ONE course (a student has one plan per course). Each function
 * is named exactly like the Java controller method and sends the Java record's field names. One more route of this controller, `entitlements`
 * (`GET /api/subscriptions/entitlements`), is a service-to-service contract that the server refuses to a browser (403), so it is not wrapped.
 *
 *   create        POST  /api/subscriptions                    MANAGE_SUBSCRIPTIONS
 *   stats         GET   /api/subscriptions/stats              RUN_REPORTS
 *   list          GET   /api/subscriptions                    OWNER, ORG_ADMIN
 *   get           GET   /api/subscriptions/{id}               an owner or administrator, the student, a guardian, or a MANAGE_SUBSCRIPTIONS / RECORD_PAYMENT holder
 *   currentOf     GET   /api/subscriptions/student/{studentId}   same as `get`; 404 "Subscription for student … not found" = the student has no plan yet
 *   renew         POST  /api/subscriptions/{id}/renew         an operator with MANAGE_SUBSCRIPTIONS: 200 and the new plan; a PARENT or STUDENT: 202 and a request
 *   requestPlan   POST  /api/subscriptions/plan-requests      PARENT or STUDENT only: 202 and a first-plan request
 *
 * A plan's `status` is derived by the server (`ACTIVE`, `EXPIRING_SOON`, `EXPIRED`) and never written by a client.
 */

/** @typedef {'PACK'|'MONTHLY'} SubscriptionType */
/** @typedef {'ACTIVE'|'EXPIRING_SOON'|'EXPIRED'} SubscriptionStatus */

/**
 * `totalSessions` is required for a PACK (at least 1) and left out for a MONTHLY plan; `endDate` must be after `startDate`. A student who already has a live
 * plan for the course answers 409.
 * @typedef {Object} CreateSubscriptionRequest
 * @property {number} studentId
 * @property {number} courseId
 * @property {SubscriptionType} type
 * @property {number} [totalSessions]
 * @property {string} startDate                   `yyyy-MM-dd`
 * @property {string} endDate
 * @property {number} price                       not negative
 */

/**
 * @typedef {Object} PlanRequestCreateRequest
 * @property {number} studentId
 * @property {number} courseId
 */

/**
 * `usedSessions` and `sessionsLeft` are present for a PACK.
 * @typedef {Object} SubscriptionResponse
 * @property {number} id
 * @property {number} studentId
 * @property {number} courseId
 * @property {SubscriptionType} type
 * @property {number} [totalSessions]
 * @property {number} [usedSessions]
 * @property {number} [sessionsLeft]
 * @property {string} startDate
 * @property {string} endDate
 * @property {number} price
 * @property {SubscriptionStatus} status
 * @property {string} updatedAt                   server-clock checkpoint for `updatedAfter`
 */

/**
 * @typedef {Object} ExpiringSoonEntry
 * @property {number} subscriptionId
 * @property {number} studentId
 * @property {string} endDate
 * @property {number} [sessionsLeft]
 */

/**
 * @typedef {Object} SubscriptionStatsResponse
 * @property {number} activeCount
 * @property {number} expiringSoonCount
 * @property {ExpiringSoonEntry[]} expiringSoon
 */

/**
 * @template T
 * @typedef {Object} PageResponse
 * @property {T[]} content
 * @property {number} page
 * @property {number} size
 * @property {number} totalElements
 * @property {number} totalPages
 */

export const subscriptionApi = {
  /**
   * Creates a plan (201); its charge is issued by the payment service from the event this publishes.
   * @param {CreateSubscriptionRequest} request
   * @returns {Promise<SubscriptionResponse>}
   */
  create: (request) => api.post('/api/subscriptions', { json: request }),

  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SubscriptionStatsResponse>}
   */
  stats: ({ signal } = {}) => api.get('/api/subscriptions/stats', { signal }),

  /**
   * Every plan of the center, newest first, a page at a time (`size` at most 100). There is no filter by student.
   * @param {{ status?: SubscriptionStatus, page?: number, size?: number, updatedAfter?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<PageResponse<SubscriptionResponse>>}
   */
  list: ({ status, page = 0, size = 20, updatedAfter, signal } = {}) => api.get('/api/subscriptions', { query: { status: status || undefined, page, size, updatedAfter }, signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SubscriptionResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/subscriptions/${id}`, { signal }),

  /**
   * The student's most recent plan (whatever its course). A 404 here means "no plan yet", not a failure.
   * @param {number} studentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SubscriptionResponse>}
   */
  currentOf: (studentId, { signal } = {}) => api.get(`/api/subscriptions/student/${studentId}`, { signal, capability: ['MANAGE_SUBSCRIPTIONS', 'RECORD_PAYMENT'] }),

  /**
   * An operator (MANAGE_SUBSCRIPTIONS) renews at once: 200 and the new plan, which starts when this one ends (today if it already has). A PARENT or STUDENT only
   * files a request: 202 and a `RenewalRequestResponse` (409 when one is already pending for this plan).
   * @param {number} id
   * @returns {Promise<SubscriptionResponse|import('./renewalRequestApi').RenewalRequestResponse>}
   */
  renew: (id) => api.post(`/api/subscriptions/${id}/renew`),

  /**
   * A family's ask for a FIRST plan on a course the student has none for (202, `firstPlan: true`); 409 when a live plan or a pending request exists.
   * @param {PlanRequestCreateRequest} request
   * @returns {Promise<import('./renewalRequestApi').RenewalRequestResponse>}
   */
  requestPlan: (request) => api.post('/api/subscriptions/plan-requests', { json: request }),
};
