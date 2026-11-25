import { api } from './client';

/**
 * ScheduleTemplateController (session-service, `/api/schedule-templates`): the weekly rule ("Tuesdays 09:00 for an hour", for a group) that the nightly job
 * or "Generate now" turns into dated sessions. A branch-limited caller only sees and changes their own branch's templates. Each function is named exactly
 * like the Java controller method.
 *
 *   create   POST  /api/schedule-templates        MANAGE_SCHEDULE_TEMPLATES
 *   list     GET   /api/schedule-templates        OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
 *   get      GET   /api/schedule-templates/{id}   OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
 *   update   PUT   /api/schedule-templates/{id}   MANAGE_SCHEDULE_TEMPLATES
 */

/** @typedef {'MONDAY'|'TUESDAY'|'WEDNESDAY'|'THURSDAY'|'FRIDAY'|'SATURDAY'|'SUNDAY'} DayOfWeek */

/**
 * The teacher defaults to the group's; a room must sit in the group's branch; `activeUntil` absent = open-ended.
 * @typedef {Object} CreateTemplateRequest
 * @property {number} groupId
 * @property {number} [teacherId]
 * @property {number} [roomId]
 * @property {DayOfWeek} weekday
 * @property {string} startTime                   `HH:mm` or `HH:mm:ss`
 * @property {number} durationMinutes             at least 1
 * @property {string} activeFrom                  `yyyy-MM-dd`
 * @property {string} [activeUntil]
 */

/**
 * Only future, unmarked sessions it generated are reconciled; past and attendance-bearing ones are left alone. `teacherId` absent keeps the current one.
 * @typedef {Object} UpdateTemplateRequest
 * @property {number} [teacherId]
 * @property {number} [roomId]
 * @property {DayOfWeek} weekday
 * @property {string} startTime
 * @property {number} durationMinutes
 * @property {string} activeFrom
 * @property {string} [activeUntil]
 * @property {boolean} active
 */

/**
 * @typedef {Object} TemplateResponse
 * @property {number} id
 * @property {number} courseId
 * @property {number} groupId
 * @property {number} teacherId
 * @property {number} [roomId]
 * @property {number} [branchId]
 * @property {DayOfWeek} weekday
 * @property {string} startTime
 * @property {number} durationMinutes
 * @property {string} activeFrom
 * @property {string} [activeUntil]
 * @property {boolean} active
 */

export const scheduleTemplateApi = {
  /**
   * @param {CreateTemplateRequest} request
   * @returns {Promise<TemplateResponse>}
   */
  create: (request) => api.post('/api/schedule-templates', { json: request }),

  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<TemplateResponse[]>}
   */
  list: ({ signal } = {}) => api.get('/api/schedule-templates', { signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<TemplateResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/schedule-templates/${id}`, { signal }),

  /**
   * @param {number} id
   * @param {UpdateTemplateRequest} request
   * @returns {Promise<TemplateResponse>}
   */
  update: (id, request) => api.put(`/api/schedule-templates/${id}`, { json: request }),
};
