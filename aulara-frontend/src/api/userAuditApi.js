import { auditPage } from './audit';

/**
 * UserAuditController (user-service, `/api/users/audit`): who created, changed, deactivated or reactivated whom, and who changed whose capabilities. OWNER, ORG_ADMIN.
 *
 *   list   GET  /api/users/audit?entity&entityId&page&size
 */
export const userAuditApi = {
  /**
   * @param {{ entity?: string, entityId?: string|number, page?: number, size?: number }} [filter]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./types').AuditPage>}
   */
  list: (filter, options) => auditPage('/api/users/audit', filter, options),
};
