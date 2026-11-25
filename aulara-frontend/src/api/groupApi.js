import { api } from './client';

/**
 * GroupController (course-service, `/api`): the groups of a course — a scheduled cohort with a teacher and a capacity. Each function is named exactly
 * like the Java controller method and sends the Java record's field names. Creating, editing and archiving need MANAGE_COURSES, like the course; reading is
 * open to every signed-in role. Archiving hides a group from the lists and stops new enrolments; nothing is deleted.
 *
 *   create         POST   /api/courses/{courseId}/groups   MANAGE_COURSES
 *   listByCourse   GET    /api/courses/{courseId}/groups   any signed-in role
 *   patch          PATCH  /api/groups/{id}                 MANAGE_COURSES
 *   archive        POST   /api/groups/{id}/archive         MANAGE_COURSES
 *   get            GET    /api/groups/{id}                 any signed-in role
 */

/**
 * @typedef {Object} GroupRequest
 * @property {string} name
 * @property {number} teacherId       an active TEACHER of the center (400 for anyone else, 404 for an unknown id)
 * @property {number} capacity        at least 1
 */

/**
 * Only what is sent changes.
 * @typedef {Object} UpdateGroupRequest
 * @property {string} [name]
 * @property {number} [teacherId]
 * @property {number} [capacity]      at least 1
 */

/**
 * `enrolledCount` is the number of ACTIVE enrolments in this group (it drives the capacity bar); `branchId` comes from the course.
 * @typedef {Object} GroupResponse
 * @property {number} id
 * @property {number} courseId
 * @property {string} name
 * @property {number} teacherId
 * @property {number} capacity
 * @property {number} [branchId]
 * @property {'ACTIVE'|'ARCHIVED'} status
 * @property {number} enrolledCount
 */

export const groupApi = {
  /**
   * Adds a group to a course (201). 409 when the course is archived.
   * @param {number} courseId
   * @param {GroupRequest} request
   * @returns {Promise<GroupResponse>}
   */
  create: (courseId, request) => api.post(`/api/courses/${courseId}/groups`, { json: request }),

  /**
   * The active groups of a course (an archived group is not listed).
   * @param {number} courseId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<GroupResponse[]>}
   */
  listByCourse: (courseId, { signal } = {}) => api.get(`/api/courses/${courseId}/groups`, { signal }),

  /**
   * @param {number} id
   * @param {UpdateGroupRequest} request
   * @returns {Promise<GroupResponse>}
   */
  patch: (id, request) => api.patch(`/api/groups/${id}`, { json: request }),

  /**
   * @param {number} id
   * @returns {Promise<GroupResponse>}
   */
  archive: (id) => api.post(`/api/groups/${id}/archive`),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<GroupResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/groups/${id}`, { signal }),
};
