import { auditPage } from './audit';

/**
 * SessionAuditController (session-service, `/api/sessions/audit`): who substituted, cancelled or rescheduled a session, and every attendance correction with its reason.
 * OWNER, ORG_ADMIN.
 *
 *   list   GET  /api/sessions/audit?entity&entityId&page&size
 */
export const sessionAuditApi = {
  /**
   * @param {{ entity?: string, entityId?: string|number, page?: number, size?: number }} [filter]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./types').AuditPage>}
   */
  list: (filter, options) => auditPage('/api/sessions/audit', filter, options),
};
