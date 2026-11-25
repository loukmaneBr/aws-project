import { api } from './client';

/**
 * HolidayController (session-service, `/api/holidays`): the center's holiday calendar — one list per center, no per-branch holidays. Each function is named
 * exactly like the Java controller method.
 *
 *   create   POST    /api/holidays        MANAGE_SCHEDULE_TEMPLATES
 *   list     GET     /api/holidays        OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
 *   delete   DELETE  /api/holidays/{id}   MANAGE_SCHEDULE_TEMPLATES
 *
 * There is no update: a holiday is added or deleted, and a second one on the same date answers 409.
 */

/**
 * @typedef {Object} CreateHolidayRequest
 * @property {string} date                        `yyyy-MM-dd`
 * @property {string} label
 */

/**
 * @typedef {Object} HolidayResponse
 * @property {number} id
 * @property {string} date
 * @property {string} label
 */

export const holidayApi = {
  /**
   * @param {CreateHolidayRequest} request
   * @returns {Promise<HolidayResponse>}
   */
  create: (request) => api.post('/api/holidays', { json: request }),

  /**
   * The holidays, optionally between two dates (`yyyy-MM-dd`).
   * @param {{ from?: string, to?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<HolidayResponse[]>}
   */
  list: ({ from, to, signal } = {}) => api.get('/api/holidays', { query: { from, to }, signal }),

  /**
   * @param {number} id
   * @returns {Promise<void>}
   */
  delete: (id) => api.delete(`/api/holidays/${id}`),
};
