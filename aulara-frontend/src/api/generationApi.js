import { api } from './client';

/**
 * GenerationController (session-service, `/api/generation`): turning the weekly schedule templates into dated sessions on demand, and seeing what a run did.
 * Each function is named exactly like the Java controller method.
 *
 *   trigger   POST  /api/generation/trigger          MANAGE_SESSIONS — idempotent, safe to press twice
 *   ledger    GET   /api/generation/ledger           OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
 */

/**
 * @typedef {Object} GenerationRunSummary
 * @property {number} organizationId
 * @property {number} created
 * @property {number} skippedHoliday
 * @property {number} conflicts
 */

/** @typedef {'CREATED'|'SKIPPED_HOLIDAY'|'CONFLICT'} GenerationOutcome */

/**
 * One row per template and date: why a day has a session, or has none.
 * @typedef {Object} GenerationLedgerResponse
 * @property {number} id
 * @property {number} templateId
 * @property {string} occurrenceDate
 * @property {GenerationOutcome} outcome
 * @property {number} [sessionId]
 */

export const generationApi = {
  /**
   * Materializes this center's horizon now instead of waiting for the nightly job.
   * @returns {Promise<GenerationRunSummary>}
   */
  trigger: () => api.post('/api/generation/trigger'),

  /**
   * What each run did for one template.
   * @param {number} templateId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<GenerationLedgerResponse[]>}
   */
  ledger: (templateId, { signal } = {}) => api.get('/api/generation/ledger', { query: { templateId }, signal }),
};
