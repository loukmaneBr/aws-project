import { api } from './client';

/**
 * SessionStatsController (session-service, `/api/sessions`): the two small figure sets the dashboards use. Each function is named exactly like the Java
 * controller method.
 *
 *   stats     GET  /api/sessions/stats      RUN_REPORTS
 *   myStats   GET  /api/sessions/my-stats   TEACHER
 */

/**
 * @typedef {Object} SessionStatsResponse
 * @property {number} sessionsToday
 * @property {number} pendingChangeRequests
 */

export const sessionStatsApi = {
  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SessionStatsResponse>}
   */
  stats: ({ signal } = {}) => api.get('/api/sessions/stats', { signal }),

  /**
   * The signed-in teacher's sessions in the current week, cancelled ones included: `{ sessionsThisWeek }`.
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<{ sessionsThisWeek: number }>}
   */
  myStats: ({ signal } = {}) => api.get('/api/sessions/my-stats', { signal }),
};
