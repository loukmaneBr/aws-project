import { api } from './client';

/**
 * TeacherController (session-service, `/api/sessions/teachers`): a teacher's weekly working hours and the per-teacher load report. Each function is named
 * exactly like the Java controller method.
 *
 *   setAvailability   PUT  /api/sessions/teachers/{id}/availability   an owner or administrator, or that teacher
 *   getAvailability   GET  /api/sessions/teachers/{id}/availability   an owner or administrator, or that teacher
 *   load              GET  /api/sessions/teachers/load                RUN_REPORTS
 *
 * A branch manager and front desk are refused the availability routes even when they hold MANAGE_SESSIONS.
 */

/**
 * @typedef {Object} AvailabilitySlotRequest
 * @property {number} dayOfWeek                   1 (Monday) to 7 (Sunday)
 * @property {string} startTime                   `HH:mm`
 * @property {string} endTime                     `HH:mm`
 * @property {number} [branchId]                  an optional hint
 */

/**
 * PUT replaces the whole list; an empty list clears it. A teacher with no slots is unrestricted.
 * @typedef {Object} SetAvailabilityRequest
 * @property {AvailabilitySlotRequest[]} slots
 */

/**
 * @typedef {Object} AvailabilityResponse
 * @property {number} id
 * @property {number} teacherUserId
 * @property {number} dayOfWeek
 * @property {string} startTime
 * @property {string} endTime
 * @property {number} [branchId]
 */

/**
 * @typedef {Object} TeacherLoadResponse
 * @property {number} teacherUserId
 * @property {number} sessionCount
 * @property {number} totalMinutes
 */

export const teacherApi = {
  /**
   * @param {number} id
   * @param {SetAvailabilityRequest} request
   * @returns {Promise<AvailabilityResponse[]>}
   */
  setAvailability: (id, request) => api.put(`/api/sessions/teachers/${id}/availability`, { json: request }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<AvailabilityResponse[]>}
   */
  getAvailability: (id, { signal } = {}) => api.get(`/api/sessions/teachers/${id}/availability`, { signal }),

  /**
   * How much each teacher is scheduled over a window (`from` and `to` are local date-times, `yyyy-MM-ddTHH:mm:ss`).
   * @param {{ from: string, to: string, signal?: AbortSignal }} options
   * @returns {Promise<TeacherLoadResponse[]>}
   */
  load: ({ from, to, signal }) => api.get('/api/sessions/teachers/load', { query: { from, to }, signal }),
};
