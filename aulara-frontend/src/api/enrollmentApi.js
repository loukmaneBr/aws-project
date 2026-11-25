import { api } from './client';

/**
 * EnrollmentController (course-service, `/api`): who is enrolled in which group. Each function is named exactly like the Java controller method.
 * Three more routes of this controller are service-to-service contracts that the server refuses to a browser (403), so they are not wrapped:
 * `rosterIds` (`GET /api/groups/{groupId}/roster-ids`), `courseIdsOfStudent` and `groupIdsOfStudent` (`GET /api/students/{studentId}/course-ids` and `…/group-ids`).
 *
 *   enroll             POST    /api/groups/{groupId}/enrollments              MANAGE_ENROLLMENTS
 *   withdraw           DELETE  /api/groups/{groupId}/enrollments/{studentId}  MANAGE_ENROLLMENTS
 *   roster             GET     /api/groups/{groupId}/roster                   OWNER, ORG_ADMIN, or the group's own teacher
 *   coursesOfStudent   GET     /api/students/{studentId}/courses              OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF, the student, or a guardian
 */

/**
 * @typedef {Object} EnrollRequest
 * @property {number} studentId       a STUDENT of the center (400 for any other role, 404 when unknown)
 */

/**
 * The student's plan status for the course of the group; UNKNOWN when the subscription service could not be asked.
 * @typedef {'UNKNOWN'|'NONE'|'ACTIVE'|'EXPIRING_SOON'|'EXPIRED'} EntitlementStatus
 */

/**
 * One enrolled student on a group roster.
 * @typedef {Object} RosterEntry
 * @property {number} studentId
 * @property {string} name
 * @property {string} enrolledAt
 * @property {EntitlementStatus} entitlement
 */

export const enrollmentApi = {
  /**
   * Enrols a student in a group (201). 409 when the group is full, archived, or the student is already enrolled; 422 `upgrade_required` when the
   * center's plan has no room for another enrolled student; 403 without MANAGE_ENROLLMENTS.
   * @param {number} groupId
   * @param {EnrollRequest} request
   * @returns {Promise<void>}
   */
  enroll: (groupId, request) => api.post(`/api/groups/${groupId}/enrollments`, { json: request }),

  /**
   * Takes a student out of a group (204). 404 when the student is not enrolled in it.
   * @param {number} groupId
   * @param {number} studentId
   * @returns {Promise<void>}
   */
  withdraw: (groupId, studentId) => api.delete(`/api/groups/${groupId}/enrollments/${studentId}`),

  /**
   * The active students of a group, with their names. An owner, an administrator or the group's own teacher may read it; a branch manager or
   * front desk is refused (403) even with MANAGE_ENROLLMENTS. `updatedAfter` (`yyyy-MM-ddTHH:mm:ss`) answers only the rows changed since.
   * @param {number} groupId
   * @param {{ updatedAfter?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<RosterEntry[]>}
   */
  roster: (groupId, { updatedAfter, signal } = {}) => api.get(`/api/groups/${groupId}/roster`, { query: { updatedAfter }, signal }),

  /**
   * A student's active courses.
   * @param {number} studentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<CourseResponse[]>}
   */
  coursesOfStudent: (studentId, { signal } = {}) => api.get(`/api/students/${studentId}/courses`, { signal }),
};
