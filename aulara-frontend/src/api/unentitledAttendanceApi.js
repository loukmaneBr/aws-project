import { api } from './client';

/**
 * UnentitledAttendanceController (subscription-service, `/api/subscriptions/unentitled`): the admin "to handle" queue of PRESENT marks that no plan could cover,
 * so no session was deducted anywhere. With the server's default setting (strict entitlement off) a student without a plan is marked anyway and lands here.
 * Owners and administrators only. Each function is named exactly like the Java controller method.
 *
 *   queue     GET   /api/subscriptions/unentitled                OWNER, ORG_ADMIN
 *   resolve   POST  /api/subscriptions/unentitled/{id}/resolve   OWNER, ORG_ADMIN — 204; only takes the entry off the queue, nothing is billed or corrected
 */

/**
 * `reason` is `NO_PLAN` today.
 * @typedef {Object} UnentitledAttendanceResponse
 * @property {number} id
 * @property {number} sessionId
 * @property {number} courseId
 * @property {number} studentId
 * @property {string} reason
 * @property {string} flaggedAt
 */

export const unentitledAttendanceApi = {
  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<UnentitledAttendanceResponse[]>}
   */
  queue: ({ signal } = {}) => api.get('/api/subscriptions/unentitled', { signal }),

  /**
   * @param {number} id
   * @returns {Promise<void>}
   */
  resolve: (id) => api.post(`/api/subscriptions/unentitled/${id}/resolve`),
};
