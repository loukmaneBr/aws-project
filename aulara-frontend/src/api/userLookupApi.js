import { api } from './client';

/**
 * UserLookupController (user-service, `/api/users`): single-person lookups. Each function is named exactly like the Java controller
 * method. The controller has two audiences: other services (inside the network, no identity) and people through the gateway, who get these
 * resolvers only as an OWNER or ORG_ADMIN.
 *
 *   getUser              GET  /api/users/{id}                              OWNER, ORG_ADMIN, or the person themselves
 *   idsByRole            GET  /api/users/ids?role=                         OWNER, ORG_ADMIN — an id list the notification fan-out uses; no screen needs it
 *   listChildren         GET  /api/users/parents/{parentId}/children       OWNER, ORG_ADMIN, or that parent
 *   listGuardians        GET  /api/users/students/{studentId}/guardians    OWNER, ORG_ADMIN
 *   getStudentRecipients GET  /api/users/students/{studentId}/parent       OWNER, ORG_ADMIN — who is told about a student (the guardians of a minor, the student themselves
 *                                                                          if adult); no screen needs it (the guardians list above is what the people screens show)
 *
 * `idsByRole` and `getStudentRecipients` are wrapped for completeness and are not called by any screen.
 */

/**
 * Who is notified about a student.
 * @typedef {Object} StudentRecipientsResponse
 * @property {number} studentId
 * @property {number[]} recipientIds
 */

export const userLookupApi = {
  /**
   * One person's list view (name, email, phone, role, status). Another person's record is a 403 unless the caller is an OWNER or ORG_ADMIN.
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<UserResponse>}
   */
  getUser: (id, { signal } = {}) => api.get(`/api/users/${id}`, { signal }),

  /**
   * The ids of the active people of one role.
   * @param {'OWNER'|'ORG_ADMIN'|'BRANCH_MANAGER'|'STAFF'|'TEACHER'|'PARENT'|'STUDENT'} role
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<number[]>}
   */
  idsByRole: (role, { signal } = {}) => api.get('/api/users/ids', { query: { role }, signal }),

  /**
   * A parent's children (each `studentId` is the child's user id). A parent reads their own; an admin reads anyone's.
   * @param {number} parentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<ChildResponse[]>}
   */
  listChildren: (parentId, { signal } = {}) => api.get(`/api/users/parents/${parentId}/children`, { signal }),

  /**
   * A student's guardians (a minor's parents; an adult has none).
   * @param {number} studentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<GuardianResponse[]>}
   */
  listGuardians: (studentId, { signal } = {}) => api.get(`/api/users/students/${studentId}/guardians`, { signal }),

  /**
   * Who is notified about a student: the guardians of a minor, the student for an adult.
   * @param {number} studentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<StudentRecipientsResponse>}
   */
  getStudentRecipients: (studentId, { signal } = {}) => api.get(`/api/users/students/${studentId}/parent`, { signal }),
};
