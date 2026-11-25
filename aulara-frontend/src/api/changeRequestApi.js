import { api } from './client';

/**
 * ChangeRequestController (session-service, `/api`): a teacher's "report a change" request and the reviewers' queue. Each function is named exactly like the
 * Java controller method.
 *
 *   create    POST  /api/sessions/{sessionId}/change-requests   TEACHER (their own PLANNED session)
 *   list      GET   /api/change-requests                        DECIDE_CHANGE_REQUESTS
 *   approve   POST  /api/change-requests/{id}/approve           DECIDE_CHANGE_REQUESTS — applies the change like an admin acting directly
 *   reject    POST  /api/change-requests/{id}/reject            DECIDE_CHANGE_REQUESTS — no side effect
 *
 * Approving or rejecting a request that is no longer PENDING answers 409. There is no route for a teacher to read their own requests back.
 */

/** @typedef {'CANCEL'|'RESCHEDULE'|'SUBSTITUTION'} ChangeRequestType */
/** @typedef {'PENDING'|'APPROVED'|'REJECTED'} ChangeRequestStatus */

/**
 * @typedef {Object} CreateChangeRequestRequest
 * @property {ChangeRequestType} type
 * @property {string} [proposedStartTime]         required for RESCHEDULE
 * @property {number} [proposedTeacherId]         required for SUBSTITUTION
 * @property {string} [note]
 */

/**
 * @typedef {Object} ChangeRequestResponse
 * @property {number} id
 * @property {number} sessionId
 * @property {number} requestedByUserId
 * @property {ChangeRequestType} type
 * @property {string} [proposedStartTime]
 * @property {number} [proposedTeacherId]
 * @property {string} [note]
 * @property {ChangeRequestStatus} status
 * @property {string} createdAt
 */

export const changeRequestApi = {
  /**
   * Files a PENDING request (201).
   * @param {number} sessionId
   * @param {CreateChangeRequestRequest} request
   * @returns {Promise<ChangeRequestResponse>}
   */
  create: (sessionId, request) => api.post(`/api/sessions/${sessionId}/change-requests`, { json: request }),

  /**
   * The review queue, optionally narrowed to one status.
   * @param {{ status?: ChangeRequestStatus, signal?: AbortSignal }} [options]
   * @returns {Promise<ChangeRequestResponse[]>}
   */
  list: ({ status, signal } = {}) => api.get('/api/change-requests', { query: { status }, signal }),

  /**
   * @param {number} id
   * @returns {Promise<ChangeRequestResponse>}
   */
  approve: (id) => api.post(`/api/change-requests/${id}/approve`),

  /**
   * @param {number} id
   * @returns {Promise<ChangeRequestResponse>}
   */
  reject: (id) => api.post(`/api/change-requests/${id}/reject`),
};
