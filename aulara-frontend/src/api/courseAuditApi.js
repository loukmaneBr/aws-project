import { auditPage } from './audit';

/**
 * CourseAuditController (course-service, `/api/academic/audit`): the course service's trail. OWNER, ORG_ADMIN. In backend version 7 course-service writes no audit rows
 * (every course, group and enrolment change leaves nothing here), so the trail answers an empty page — docs/DEFERRED.md, D34.
 *
 *   list   GET  /api/academic/audit?entity&entityId&page&size
 */
export const courseAuditApi = {
  /**
   * @param {{ entity?: string, entityId?: string|number, page?: number, size?: number }} [filter]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./types').AuditPage>}
   */
  list: (filter, options) => auditPage('/api/academic/audit', filter, options),
};
