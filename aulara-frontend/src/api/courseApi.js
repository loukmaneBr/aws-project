import { api } from './client';

/**
 * CourseController (course-service, `/api/courses`): the school's courses. A course is only `{ name, branchId }`; its teacher, capacity and schedule
 * live on its groups (`groupApi`), and students are enrolled in a group (`enrollmentApi`). Each function is named exactly like the Java controller
 * method and sends the Java record's field names. Archiving hides a course from the lists and stops new groups and enrolments; nothing is deleted.
 *
 *   create    POST   /api/courses                MANAGE_COURSES
 *   patch     PATCH  /api/courses/{id}           MANAGE_COURSES
 *   archive   POST   /api/courses/{id}/archive   MANAGE_COURSES
 *   get       GET    /api/courses/{id}           any signed-in role
 *   list      GET    /api/courses                any signed-in role (`mine=true`: a TEACHER's own courses)
 */

/**
 * @typedef {Object} CourseRequest
 * @property {string} name
 * @property {number} [branchId]       absent = a course for the whole center
 */

/**
 * Only what is sent changes.
 * @typedef {Object} UpdateCourseRequest
 * @property {string} [name]
 * @property {number} [branchId]
 */

/**
 * `enrolledCount` is the number of ACTIVE enrolments across all the course's groups.
 * @typedef {Object} CourseResponse
 * @property {number} id
 * @property {string} name
 * @property {number} [branchId]       absent for a whole-center course
 * @property {'ACTIVE'|'ARCHIVED'} status
 * @property {number} enrolledCount
 */

export const courseApi = {
  /**
   * Creates a course (201). 400 for a blank name or a branch that is not the center's.
   * @param {CourseRequest} request
   * @returns {Promise<CourseResponse>}
   */
  create: (request) => api.post('/api/courses', { json: request }),

  /**
   * @param {number} id
   * @param {UpdateCourseRequest} request
   * @returns {Promise<CourseResponse>}
   */
  patch: (id, request) => api.patch(`/api/courses/${id}`, { json: request }),

  /**
   * @param {number} id
   * @returns {Promise<CourseResponse>}
   */
  archive: (id) => api.post(`/api/courses/${id}/archive`),

  /**
   * One course (404 when it is unknown or archived away from view).
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<CourseResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/courses/${id}`, { signal }),

  /**
   * The active courses. `mine: true` is for a TEACHER only (anyone else gets a 403) and answers the courses they teach a group of.
   * @param {{ mine?: boolean, signal?: AbortSignal }} [options]
   * @returns {Promise<CourseResponse[]>}
   */
  list: ({ mine, signal } = {}) => api.get('/api/courses', { query: { mine }, signal }),
};
