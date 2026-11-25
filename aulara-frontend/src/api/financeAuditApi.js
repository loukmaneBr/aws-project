import { auditPage } from './audit';

/**
 * FinanceAuditController (payment-service, `/api/finance/audit`): charges voided and payments put on charges by hand, with who did it and why. OWNER, ORG_ADMIN.
 *
 *   list   GET  /api/finance/audit?entity&entityId&page&size
 */
export const financeAuditApi = {
  /**
   * @param {{ entity?: string, entityId?: string|number, page?: number, size?: number }} [filter]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./types').AuditPage>}
   */
  list: (filter, options) => auditPage('/api/finance/audit', filter, options),
};
