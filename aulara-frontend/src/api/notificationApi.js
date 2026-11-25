import { api } from './client';

/**
 * NotificationController (notification-service, `/api/notifications`): other services publish events (an absence is recorded, a session is cancelled, a charge is raised, a
 * plan request needs an answer…) and this service turns each into one notification per recipient. Everything is the caller's OWN data (the server scopes it by who is signed
 * in) except the broadcast. Each function is named exactly like the Java controller method and sends the Java record's field names. The server stamps what it stores with
 * its own clock — UTC with no offset — which the client marks as UTC (utils/serverTime.js). The title and message are written by the server in English; there is no key to
 * translate them from.
 *
 *   list              GET  /api/notifications                everyone signed in, their own
 *   unreadCount       GET  /api/notifications/unread-count   everyone signed in
 *   markRead          POST /api/notifications/{id}/read      the notification's owner (someone else's is 403, an unknown id 404)
 *   markAllRead       POST /api/notifications/read-all       everyone signed in
 *   broadcast         POST /api/notifications/broadcast      OWNER, ORG_ADMIN
 *   preferences       GET  /api/notifications/preferences    everyone signed in
 *   updatePreferences PUT  /api/notifications/preferences    everyone signed in
 */

/** @typedef {'INFO'|'ALERT'|'WARNING'} NotificationType */
/** @typedef {'SESSION'|'SUBSCRIPTION'|'PAYMENT'|'CHARGE'|'CHANGE_REQUEST'|'ORGANIZATION'|'BROADCAST'} RelatedEntityType */
/** @typedef {'IN_APP'|'EMAIL'|'PUSH'} Channel */
/** @typedef {'PENDING'|'SENT'|'FAILED'|'SKIPPED'} SendState */

/**
 * Per channel delivery status; only staff (not a parent or a student) get it. SKIPPED is a visible, deliberate non-send (a recipient with no email, say).
 * @typedef {Object} SendStatusView
 * @property {Channel} channel
 * @property {SendState} state
 * @property {number} attempts
 * @property {string} [lastError]
 * @property {string} [sentAt]
 */

/**
 * A notification. Its `id` is a STRING (not a number); `relatedEntityId` may be absent.
 * @typedef {Object} NotificationResponse
 * @property {string} id
 * @property {NotificationType} type
 * @property {string} title
 * @property {string} message
 * @property {RelatedEntityType} relatedEntityType
 * @property {number} [relatedEntityId]
 * @property {boolean} read
 * @property {string} createdAt
 * @property {string} updatedAt                   changes when the row is marked read
 * @property {SendStatusView[]} [sendStatuses]
 */

/**
 * The audience is `all`, some `roles`, named `userIds`, or any mix; an empty audience answers 400. `type` defaults to INFO.
 * @typedef {Object} BroadcastRequest
 * @property {boolean} [all]
 * @property {string[]} [roles]                   backend roles: OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF, TEACHER, PARENT, STUDENT
 * @property {number[]} [userIds]
 * @property {NotificationType} [type]
 * @property {string} title                       not blank
 * @property {string} message                     not blank
 */

/**
 * Only the fields sent change. `inAppEnabled: false` is refused (400): the in-app bell is the mandatory floor.
 * @typedef {Object} UpdatePreferencesRequest
 * @property {boolean} [inAppEnabled]
 * @property {boolean} [pushEnabled]
 * @property {boolean} [emailEnabled]
 * @property {boolean} [attendanceReminders]
 */

/**
 * @typedef {Object} PreferencesResponse
 * @property {number} userId
 * @property {boolean} inAppEnabled
 * @property {boolean} pushEnabled
 * @property {boolean} emailEnabled
 * @property {boolean} attendanceReminders
 */

export const notificationApi = {
  /**
   * Newest first. `unread: true` keeps only the unread ones; `updatedAfter` (`yyyy-MM-ddTHH:mm:ss`) answers only what changed since.
   * @param {{ unread?: boolean, page?: number, size?: number, updatedAfter?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<import('./types').PageResponse<NotificationResponse>>}
   */
  list: ({ unread = false, page = 0, size = 20, updatedAfter, signal } = {}) =>
    api.get('/api/notifications', { query: { unread: unread || undefined, page, size, updatedAfter }, signal }),

  /**
   * The bell's badge.
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<{ unread: number }>}
   */
  unreadCount: ({ signal } = {}) => api.get('/api/notifications/unread-count', { signal }),

  /**
   * @param {string} id
   * @returns {Promise<{ read: boolean }>}
   */
  markRead: (id) => api.post(`/api/notifications/${id}/read`),

  /**
   * @returns {Promise<{ updated: number }>}
   */
  markAllRead: () => api.post('/api/notifications/read-all'),

  /**
   * Sends a notice into people's inboxes; a one-off fan-out (the server keeps no list of what was sent).
   * @param {BroadcastRequest} request
   * @returns {Promise<{ recipients: number }>}
   */
  broadcast: (request) => api.post('/api/notifications/broadcast', { json: request }),

  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PreferencesResponse>}
   */
  preferences: ({ signal } = {}) => api.get('/api/notifications/preferences', { signal }),

  /**
   * @param {UpdatePreferencesRequest} request
   * @returns {Promise<PreferencesResponse>}
   */
  updatePreferences: (request) => api.put('/api/notifications/preferences', { json: request }),
};
