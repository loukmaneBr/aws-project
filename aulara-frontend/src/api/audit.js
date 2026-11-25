import { api } from './client';

/**
 * The one read every audit controller shares (`AbstractAuditController` in aulara-common): `GET <prefix>?entity&entityId&page&size`, OWNER or ORG_ADMIN only, always scoped
 * to the caller's center. Each service answers for its own trail (there is no cross-service aggregator), so there is one object per controller —
 * `userAuditApi`, `courseAuditApi`, `organizationAuditApi`, `sessionAuditApi`, `financeAuditApi` — and each one's `list` is this call on its own prefix.
 *
 * Every audit `at` is the database's clock: UTC with no offset ("2026-10-10T13:07:27.44214"); the client marks it as UTC (utils/serverTime.js). The entry and page shapes (`AuditEntry`, `AuditPage`) are in `types.js`; `entity` is the exact kind of record and `entityId` narrows to one.
 *
 * @param {string} path                         the controller's route prefix
 * @param {{ entity?: string, entityId?: string|number, page?: number, size?: number }} [filter]
 * @param {{ signal?: AbortSignal }} [options]
 * @returns {Promise<import('./types').AuditPage>}
 */
export const auditPage = (path, { entity, entityId, page = 0, size = 20 } = {}, { signal } = {}) =>
  api.get(path, { query: { entity: entity || undefined, entityId: entityId || undefined, page, size }, signal });
