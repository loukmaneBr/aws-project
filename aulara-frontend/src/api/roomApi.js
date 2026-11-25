import { api } from './client';

/**
 * RoomController (session-service, `/api/rooms`): the physical rooms of each branch. A branch-limited holder is confined server-side to their own
 * branches. Each function is named exactly like the Java controller method.
 *
 *   create   POST  /api/rooms         MANAGE_ROOMS
 *   list     GET   /api/rooms         OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
 *   get      GET   /api/rooms/{id}    OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
 *   update   PUT   /api/rooms/{id}    MANAGE_ROOMS
 */

/**
 * The name is unique within the branch.
 * @typedef {Object} CreateRoomRequest
 * @property {number} branchId
 * @property {string} name
 */

/**
 * The branch never moves. `active` is not optional: a PUT sets it.
 * @typedef {Object} UpdateRoomRequest
 * @property {string} name
 * @property {boolean} active
 */

/**
 * @typedef {Object} RoomResponse
 * @property {number} id
 * @property {number} branchId
 * @property {string} name
 * @property {boolean} active
 */

export const roomApi = {
  /**
   * @param {CreateRoomRequest} request
   * @returns {Promise<RoomResponse>}
   */
  create: (request) => api.post('/api/rooms', { json: request }),

  /**
   * @param {{ branchId?: number, signal?: AbortSignal }} [options]
   * @returns {Promise<RoomResponse[]>}
   */
  list: ({ branchId, signal } = {}) => api.get('/api/rooms', { query: { branchId }, signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<RoomResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/rooms/${id}`, { signal }),

  /**
   * @param {number} id
   * @param {UpdateRoomRequest} request
   * @returns {Promise<RoomResponse>}
   */
  update: (id, request) => api.put(`/api/rooms/${id}`, { json: request }),
};
