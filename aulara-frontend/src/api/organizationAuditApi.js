import { auditPage } from './audit';

/**
 * OrganizationAuditController (organization-service, `/api/organization/audit`): what was done to the center itself — status changes, plan and invoice decisions, data
 * exports. OWNER, ORG_ADMIN.
 *
 *   list   GET  /api/organization/audit?entity&entityId&page&size
 */
export const organizationAuditApi = {
  /**
   * @param {{ entity?: string, entityId?: string|number, page?: number, size?: number }} [filter]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./types').AuditPage>}
   */
  list: (filter, options) => auditPage('/api/organization/audit', { size: 15, ...filter }, options),
};
