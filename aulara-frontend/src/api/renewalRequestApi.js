import { api } from './client';

/**
 * RenewalRequestController (subscription-service, `/api/renewal-requests`): the review queue of what families ask for — a renewal of a plan they have, or a
 * first plan for a course they have none for. Owners and administrators only (a role check, not a capability: front desk is refused). Each function is named
 * exactly like the Java controller method.
 *
 *   list      GET   /api/renewal-requests                OWNER, ORG_ADMIN
 *   approve   POST  /api/renewal-requests/{id}/approve   OWNER, ORG_ADMIN — a renewal needs no body; a first-plan request needs `ApprovePlanRequest`
 *   reject    POST  /api/renewal-requests/{id}/reject    OWNER, ORG_ADMIN
 *
 * A request that is already decided answers 409; approving a first-plan request without the details answers 400.
 */

/** @typedef {'PENDING'|'APPROVED'|'REJECTED'} RenewalStatus */

/**
 * The commercial terms of a first plan; the student and the course come from the stored request. `totalSessions` is required for a PACK and left out for MONTHLY.
 * @typedef {Object} ApprovePlanRequest
 * @property {'PACK'|'MONTHLY'} type
 * @property {number} [totalSessions]
 * @property {string} startDate
 * @property {string} endDate
 * @property {number} price
 */

/**
 * `subscriptionId` names the plan a renewal repeats and is absent for a first plan; `courseId` is set for a first plan. `firstPlan` tells which approval path it needs.
 * @typedef {Object} RenewalRequestResponse
 * @property {number} id
 * @property {number} [subscriptionId]
 * @property {number} studentId
 * @property {number} [courseId]
 * @property {number} requestedByUserId
 * @property {RenewalStatus} status
 * @property {boolean} firstPlan
 * @property {string} createdAt
 */

export const renewalRequestApi = {
  /**
   * @param {{ status?: RenewalStatus, signal?: AbortSignal }} [options]
   * @returns {Promise<RenewalRequestResponse[]>}
   */
  list: ({ status, signal } = {}) => api.get('/api/renewal-requests', { query: { status: status || undefined }, signal }),

  /**
   * Answers the plan that was created (and its charge).
   * @param {number} id
   * @param {ApprovePlanRequest} [details]
   * @returns {Promise<import('./subscriptionApi').SubscriptionResponse>}
   */
  approve: (id, details) => api.post(`/api/renewal-requests/${id}/approve`, details ? { json: details } : undefined),

  /**
   * @param {number} id
   * @returns {Promise<RenewalRequestResponse>}
   */
  reject: (id) => api.post(`/api/renewal-requests/${id}/reject`),
};
