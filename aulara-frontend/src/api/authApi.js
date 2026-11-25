import { api } from './client';

/**
 * AuthController (user-service, `/api/users`): sign in, keep the session alive, recover a password, and the signed-in
 * person's own profile. There is no public registration; accounts are created by the center (`userAdminApi.create`).
 * Each function is named exactly like the Java controller method and sends the Java record's field names.
 *
 *   login            POST   /api/users/login            open
 *   refresh          POST   /api/users/refresh          open
 *   logout           POST   /api/users/logout           any signed-in person
 *   changePassword   POST   /api/users/me/password      any signed-in person
 *   forgotPassword   POST   /api/users/forgot-password  open
 *   resetPassword    POST   /api/users/reset-password   open
 *   me               GET    /api/users/me               any signed-in person
 *   updateMe         PATCH  /api/users/me               any signed-in person
 */

/**
 * @typedef {'OWNER'|'ORG_ADMIN'|'BRANCH_MANAGER'|'STAFF'|'TEACHER'|'PARENT'|'STUDENT'} Role
 * @typedef {'ACTIVE'|'INACTIVE'} UserStatus
 * @typedef {'MINOR'|'ADULT'} StudentType
 * @typedef {'RECORD_PAYMENT'|'VIEW_FINANCE'|'MARK_ATTENDANCE'|'MANAGE_SESSIONS'|'MANAGE_SCHEDULE_TEMPLATES'|'DECIDE_CHANGE_REQUESTS'|'MANAGE_ENROLLMENTS'|'MANAGE_COURSES'|'MANAGE_ROOMS'|'MANAGE_USERS'|'RUN_REPORTS'|'MANAGE_SUBSCRIPTIONS'} Capability
 */

/**
 * `organizationSlug` selects the center to sign in to (the branded login); omitted, the default center is used.
 * @typedef {Object} LoginRequest
 * @property {string} email                 a valid email
 * @property {string} password
 * @property {string} [organizationSlug]
 */

/**
 * @typedef {Object} RefreshRequest
 * @property {string} refreshToken
 */

/**
 * Supplying the device's `refreshToken` revokes that whole family, so the session cannot be resumed.
 * @typedef {Object} LogoutRequest
 * @property {string} [refreshToken]
 */

/**
 * `refreshToken` is optional; when present it keeps THIS device signed in while every other device is signed out.
 * @typedef {Object} ChangePasswordRequest
 * @property {string} currentPassword
 * @property {string} newPassword           8–100 characters
 * @property {string} [refreshToken]
 */

/**
 * `slug` scopes the email to a center.
 * @typedef {Object} ForgotPasswordRequest
 * @property {string} slug
 * @property {string} email                 a valid email
 */

/**
 * @typedef {Object} ResetPasswordRequest
 * @property {string} token
 * @property {string} newPassword           8–100 characters
 */

/**
 * Every field is optional; a blank phone clears it, a blank name is refused. Nothing else can be changed here.
 * @typedef {Object} UpdateOwnProfileRequest
 * @property {string} [name]                at most 255 characters
 * @property {string} [phone]               at most 50 characters
 */

/**
 * Returned by `login` and `refresh`. `expiresInSeconds` is the access token's life (1 hour), so the app can refresh before
 * a 401. The refresh token rotates: the one just used is dead.
 * @typedef {Object} AuthResponse
 * @property {string} token
 * @property {string} refreshToken
 * @property {Role} role
 * @property {number} userId
 * @property {number} expiresInSeconds
 */

/**
 * @typedef {Object} GuardianResponse
 * @property {number} userId
 * @property {string} name
 * @property {string} email
 * @property {string} phone
 */

/**
 * `studentId` is the child's user id (the system-wide studentId).
 * @typedef {Object} ChildResponse
 * @property {number} studentId
 * @property {string} name
 * @property {StudentType} type
 * @property {string} dateOfBirth           `yyyy-MM-dd`
 */

/**
 * Role-aware detail used by `me` and `userAdminApi.get`; sections that do not apply to the role are absent from the JSON.
 * `branchIds` and `capabilities` appear for BRANCH_MANAGER, STAFF and TEACHER: an empty `branchIds` means the whole center,
 * an empty `capabilities` means none delegated.
 * @typedef {Object} UserDetailResponse
 * @property {number} id
 * @property {string} name
 * @property {string} email
 * @property {string} phone
 * @property {Role} role
 * @property {UserStatus} status
 * @property {StudentType} [studentType]            STUDENT
 * @property {string} [dateOfBirth]                 STUDENT, `yyyy-MM-dd`
 * @property {GuardianResponse[]} [guardians]       STUDENT
 * @property {string} [subjectArea]                 TEACHER
 * @property {ChildResponse[]} [children]           PARENT
 * @property {number[]} [branchIds]                 BRANCH_MANAGER / STAFF / TEACHER
 * @property {Capability[]} [capabilities]          BRANCH_MANAGER / STAFF / TEACHER
 */

export const authApi = {
  /**
   * Signs in to a center. A wrong password, an unknown email and an unknown or suspended center all answer the same 401;
   * a center whose trial has ended answers 403 `subscription_locked` to everyone but its owner.
   * @param {LoginRequest} request
   * @returns {Promise<AuthResponse>}
   */
  login: (request) => api.post('/api/users/login', { json: request, auth: false }),

  /**
   * Exchanges a refresh token for a new access token and the refresh token that replaces it. A refusal is a 401 with code
   * `refresh_invalid`, `refresh_expired`, `refresh_reused` (the token leaked; the whole device family is revoked) or `refresh_revoked`.
   * @param {RefreshRequest} request
   * @returns {Promise<AuthResponse>}
   */
  refresh: (request) => api.post('/api/users/refresh', { json: request, auth: false }),

  /**
   * Ends the session (204). The access token stops working at once; a `refreshToken` in the body revokes the device's family.
   * @param {LogoutRequest} [request]
   * @returns {Promise<void>}
   */
  logout: (request = {}) => api.post('/api/users/logout', { json: request }),

  /**
   * Changes the signed-in person's password (204) and signs out every other device. A wrong `currentPassword` is a plain 401
   * (no code), which is why this call does not end the session; an invalid `newPassword` is a 400 with `fieldErrors`.
   * @param {ChangePasswordRequest} request
   * @returns {Promise<void>}
   */
  changePassword: (request) => api.post('/api/users/me/password', { json: request, expectUnauthorized: true }),

  /**
   * Starts password recovery. Always 202, whether or not the account exists. A malformed `email` is a 400.
   * @param {ForgotPasswordRequest} request
   * @returns {Promise<void>}
   */
  forgotPassword: (request) => api.post('/api/users/forgot-password', { json: request, auth: false }),

  /**
   * Redeems the token of the emailed link and sets the new password (204); every existing session of the account ends.
   * An unknown, used or expired token is a 400 without `fieldErrors`.
   * @param {ResetPasswordRequest} request
   * @returns {Promise<void>}
   */
  resetPassword: (request) => api.post('/api/users/reset-password', { json: request, auth: false }),

  /**
   * The signed-in person and the profile of their role.
   * @returns {Promise<UserDetailResponse>}
   */
  me: () => api.get('/api/users/me'),

  /**
   * The signed-in person edits their own name and phone (every role, only themselves). Answers the updated person.
   * @param {UpdateOwnProfileRequest} request
   * @returns {Promise<UserDetailResponse>}
   */
  updateMe: (request) => api.patch('/api/users/me', { json: request }),
};
