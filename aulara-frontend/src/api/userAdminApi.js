import { api } from './client';

/**
 * UserAdminController (user-service, `/api/users`): the center's own tool for accounts, scoped to the caller's center. Each function is
 * named exactly like the Java controller method and sends the Java record's field names. Who may call (the server checks every one):
 *
 *   create              POST   /api/users                                  by target role: OWNER creates OWNER / ORG_ADMIN; OWNER or
 *                                                                          ORG_ADMIN a BRANCH_MANAGER; OWNER, ORG_ADMIN or BRANCH_MANAGER a
 *                                                                          STAFF or TEACHER (a branch manager only inside their own branches,
 *                                                                          and without capabilities); any of the four a STUDENT or PARENT
 *   update              PATCH  /api/users/{id}                             OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF (a desk role only on
 *                                                                          families; a branch manager also on their branches' staff and teachers)
 *   updateCapabilities  PATCH  /api/users/{id}/capabilities                OWNER, ORG_ADMIN
 *   deactivate          DELETE /api/users/{id}                             as `update`; the last active OWNER is a 409
 *   reactivate          POST   /api/users/{id}/reactivate                  as `update`; a TEACHER counts against the plan again (422)
 *   search              GET    /api/users                                  OWNER, ORG_ADMIN; BRANCH_MANAGER and STAFF only with role=STUDENT or PARENT
 *   capabilityCatalog   GET    /api/users/capabilities/catalog             OWNER, ORG_ADMIN
 *   detail              GET    /api/users/{id}/detail                      OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
 *   replaceGuardians    PUT    /api/users/students/{studentId}/guardians   OWNER, ORG_ADMIN
 *   stats               GET    /api/users/stats                            RUN_REPORTS
 */

/**
 * @typedef {'RECEPTION'|'FINANCE'|'BRANCH_LEAD'} CapabilityPreset
 */

/**
 * The admin's "New user" body. Conditional rules the server enforces: a STUDENT needs `studentType`; a MINOR needs at least one
 * guardian and no `email` or `password`; every other account needs `email` and `password` (8–100 characters); `subjectArea` is for a
 * TEACHER; `branchIds` (empty = the whole center) for BRANCH_MANAGER, STAFF and TEACHER; `capabilityPreset` and/or `capabilities`
 * (unioned) for BRANCH_MANAGER, STAFF and TEACHER, set by an OWNER or ORG_ADMIN only. Left out, a new BRANCH_MANAGER gets BRANCH_LEAD,
 * a new STAFF RECEPTION and a new TEACHER nothing; an explicit empty `capabilities` means exactly none.
 * @typedef {Object} AdminCreateUserRequest
 * @property {string} name
 * @property {string} [email]
 * @property {string} [password]
 * @property {string} [phone]
 * @property {Role} role
 * @property {StudentType} [studentType]
 * @property {string} [dateOfBirth]            `yyyy-MM-dd`
 * @property {string} [subjectArea]
 * @property {number[]} [guardianUserIds]
 * @property {number[]} [branchIds]
 * @property {CapabilityPreset} [capabilityPreset]
 * @property {Capability[]} [capabilities]
 */

/**
 * PATCH body: every field optional, only what is sent changes. `branchIds` replaces a BRANCH_MANAGER / STAFF / TEACHER's branches
 * (an empty list makes them center-wide again) and is for an OWNER or ORG_ADMIN only. A minor has no login `email` to add.
 * @typedef {Object} UpdateUserRequest
 * @property {string} [name]
 * @property {string} [email]
 * @property {string} [phone]
 * @property {string} [subjectArea]            TEACHER only
 * @property {string} [dateOfBirth]            STUDENT only, `yyyy-MM-dd`
 * @property {number[]} [branchIds]
 */

/**
 * The complete list of delegated capabilities (an empty list clears them).
 * @typedef {Object} UpdateCapabilitiesRequest
 * @property {Capability[]} capabilities
 */

/**
 * The complete set of guardians of a minor student: what is not listed is unlinked, what is new is linked. At least one, each an
 * active parent of the center.
 * @typedef {Object} UpdateGuardiansRequest
 * @property {number[]} guardianUserIds
 */

/**
 * A person in a list (the password is never sent).
 * @typedef {Object} UserResponse
 * @property {number} id
 * @property {string} name
 * @property {string} [email]                  absent for a minor student
 * @property {string} [phone]
 * @property {Role} role
 * @property {UserStatus} status
 */

/**
 * @typedef {Object} UserStatsResponse
 * @property {number} activeStudents
 * @property {Object<string, number>} countsByRole   role name → active people
 */

/**
 * One house preset with what it contains (the Java record `CapabilityCatalogResponse.Preset`).
 * @typedef {Object} Preset
 * @property {CapabilityPreset} code
 * @property {Capability[]} capabilities
 */

/**
 * What an owner or administrator can delegate, and the house presets: so no screen hard-codes either list. `MANAGE_USERS`
 * exists in the code but is deliberately never offered here (user management stays role-gated), so a picker built from
 * this answer never offers it.
 * @typedef {Object} CapabilityCatalogResponse
 * @property {Capability[]} capabilities
 * @property {Preset[]} presets
 */

export const userAdminApi = {
  /**
   * Creates an account (201). Errors: 400 with `fieldErrors` or a rule ("A minor student requires at least one guardian…"), 403 (the
   * caller may not create that role), 409 when the email is already used in the center, 422 `upgrade_required` for a TEACHER beyond the plan.
   * @param {AdminCreateUserRequest} request
   * @returns {Promise<UserDetailResponse>}
   */
  create: (request) => api.post('/api/users', { json: request }),

  /**
   * Edits a person (only the fields sent). 409 for an email already used; 403 when the caller may not manage that person (only an OWNER
   * manages an OWNER or ORG_ADMIN account; a desk role manages families only).
   * @param {number} id
   * @param {UpdateUserRequest} request
   * @returns {Promise<UserDetailResponse>}
   */
  update: (id, request) => api.patch(`/api/users/${id}`, { json: request }),

  /**
   * Replaces a BRANCH_MANAGER / STAFF / TEACHER's capabilities; answers the list now held. A 400 for a role that cannot hold them.
   * @param {number} id
   * @param {UpdateCapabilitiesRequest} request
   * @returns {Promise<Capability[]>}
   */
  updateCapabilities: (id, request) => api.patch(`/api/users/${id}/capabilities`, { json: request }),

  /**
   * The account stops working at once (every session of it ends); nothing is deleted (204). The last active OWNER is a 409.
   * @param {number} id
   * @returns {Promise<void>}
   */
  deactivate: (id) => api.delete(`/api/users/${id}`),

  /**
   * Lets an inactive account sign in again (204). A TEACHER counts against the plan's teacher limit again: 422 `upgrade_required`.
   * @param {number} id
   * @returns {Promise<void>}
   */
  reactivate: (id) => api.post(`/api/users/${id}/reactivate`),

  /**
   * The people list, filtered, sorted and paged by the server. `sort` is `name|email|role|status|createdAt` with `,asc` or `,desc`;
   * `size` is at most 100; `branchId` keeps people assigned to that branch. A BRANCH_MANAGER or STAFF must pass `role=STUDENT` or
   * `role=PARENT`, or the server answers 403.
   * @param {{ q?: string, role?: Role, status?: UserStatus, branchId?: number|string, sort?: string, page?: number, size?: number }} [query]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PageResponse<UserResponse>>}
   */
  search: ({ q, role, status, branchId, sort, page = 0, size = 20 } = {}, { signal } = {}) =>
    api.get('/api/users', { query: { q, role, status, branchId, sort, page, size }, signal }),

  /**
   * The live list of delegable capabilities and presets. Owners and administrators only: nobody else edits capabilities, so nobody
   * else loads it (a 403 for everyone else).
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<CapabilityCatalogResponse>}
   */
  capabilityCatalog: ({ signal } = {}) => api.get('/api/users/capabilities/catalog', { signal }),

  /**
   * One person with everything an admin edits: guardians (a minor), children (a parent), branches and capabilities (staff).
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<UserDetailResponse>}
   */
  detail: (id, { signal } = {}) => api.get(`/api/users/${id}/detail`, { signal }),

  /**
   * Sets the guardians of a MINOR student to exactly this list; answers the guardians now linked. 400 for an adult student, an empty
   * list or someone who is not an active parent of the center.
   * @param {number} studentId
   * @param {UpdateGuardiansRequest} request
   * @returns {Promise<GuardianResponse[]>}
   */
  replaceGuardians: (studentId, request) => api.put(`/api/users/students/${studentId}/guardians`, { json: request }),

  /**
   * Dashboard figures owned by the user service (needs RUN_REPORTS).
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<UserStatsResponse>}
   */
  stats: ({ signal } = {}) => api.get('/api/users/stats', { signal }),
};
