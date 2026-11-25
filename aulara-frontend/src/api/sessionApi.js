import { api } from './client';

/**
 * SessionController (session-service, `/api/sessions`): the dated class sessions. A session belongs to a group; its course, teacher and branch come from
 * that group, so a response carries both `courseId` and `groupId`. Each function is named exactly like the Java controller method and sends the Java
 * record's field names. A schedule clash answers 409 `schedule_conflict` (`ApiError.scheduleConflict` names what clashed). Date-times are local
 * (`yyyy-MM-ddTHH:mm:ss`, no zone).
 *
 *   create       POST  /api/sessions                    MANAGE_SESSIONS
 *   list         GET   /api/sessions                    everyone signed in, scoped by role (admins all; teacher own; student own courses; parent children's)
 *   get          GET   /api/sessions/{id}               everyone signed in, for a session in their scope
 *   cancel       POST  /api/sessions/{id}/cancel        MANAGE_SESSIONS
 *   reschedule   POST  /api/sessions/{id}/reschedule    MANAGE_SESSIONS
 *   substitute   POST  /api/sessions/{id}/substitute    MANAGE_SESSIONS
 */

/**
 * @typedef {Object} CreateSessionRequest
 * @property {number} groupId                     the teacher and branch come from the group
 * @property {string} startTime
 * @property {string} [endTime]                   defaults to one hour after the start
 * @property {number} [roomId]
 * @property {number} [makeupForSessionId]        only for a CANCELLED session
 */

/**
 * The new PLANNED session replaces the original, which is marked RESCHEDULED.
 * @typedef {Object} RescheduleRequest
 * @property {string} newStartTime
 * @property {string} [newEndTime]                defaults to one hour after the start
 * @property {number} [newRoomId]                 absent = the replacement keeps the original's room
 */

/**
 * @typedef {Object} SubstituteRequest
 * @property {number} substituteTeacherId
 */

/** @typedef {'PLANNED'|'COMPLETED'|'CANCELLED'|'RESCHEDULED'} SessionStatus */

/**
 * `courseName` is filled on single-session reads only. Absent fields are left out of the JSON.
 * @typedef {Object} SessionResponse
 * @property {number} id
 * @property {number} courseId
 * @property {number} groupId
 * @property {string} [courseName]
 * @property {number} teacherId
 * @property {number} [roomId]
 * @property {number} [originalTeacherId]
 * @property {number} [substituteTeacherId]
 * @property {number} [makeupForSessionId]
 * @property {string} startTime
 * @property {string} endTime
 * @property {SessionStatus} status
 * @property {number} [supersededBySessionId]
 * @property {string} updatedAt                   server-clock checkpoint for `updatedAfter`
 */

export const sessionApi = {
  /**
   * Creates a session (201). 409 `schedule_conflict` when the teacher or the room is busy then; 400 for a make-up of a session that is not CANCELLED.
   * @param {CreateSessionRequest} request
   * @returns {Promise<SessionResponse>}
   */
  create: (request) => api.post('/api/sessions', { json: request }),

  /**
   * The sessions in the caller's scope, at most 500. `scope` is `today`, `upcoming` or `past`; `updatedAfter` answers only the rows changed since.
   * @param {{ scope?: 'today'|'upcoming'|'past', status?: SessionStatus, courseId?: number, updatedAfter?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<SessionResponse[]>}
   */
  list: ({ scope, status, courseId, updatedAfter, signal } = {}) => api.get('/api/sessions', { query: { scope, status, courseId, updatedAfter }, signal }),

  /**
   * One session, with its `courseName`.
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SessionResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/sessions/${id}`, { signal }),

  /**
   * @param {number} id
   * @returns {Promise<SessionResponse>}
   */
  cancel: (id) => api.post(`/api/sessions/${id}/cancel`),

  /**
   * 409 `schedule_conflict` when the new time clashes for the teacher or the room.
   * @param {number} id
   * @param {RescheduleRequest} request
   * @returns {Promise<SessionResponse>}
   */
  reschedule: (id, request) => api.post(`/api/sessions/${id}/reschedule`, { json: request }),

  /**
   * Puts another teacher in front of this one session; `originalTeacherId` keeps the usual one.
   * @param {number} id
   * @param {SubstituteRequest} request
   * @returns {Promise<SessionResponse>}
   */
  substitute: (id, request) => api.post(`/api/sessions/${id}/substitute`, { json: request }),
};
