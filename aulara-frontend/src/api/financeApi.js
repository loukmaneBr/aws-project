import { api } from './client';

/**
 * FinanceController (payment-service, `/api/finance`): the owner's "Monday screen" and the desk's debtors feed. This is the center's money with its families — the center's
 * own subscription to Aulara is a different thing (`tenantOrganizationApi.subscription`, Settings → Plan and billing). Each function is named exactly like the Java
 * controller method.
 *
 *   summary   GET  /api/finance/summary   OWNER, ORG_ADMIN only
 *   debtors   GET  /api/finance/debtors   staff holding VIEW_FINANCE
 */

/**
 * @template T
 * @typedef {Object} PageResponse
 * @property {T[]} content
 * @property {number} page
 * @property {number} size
 * @property {number} totalElements
 * @property {number} totalPages
 */

/**
 * @typedef {Object} DebtorResponse
 * @property {number} studentId
 * @property {number} outstanding
 */

/**
 * A `branchId` of null is the "unassigned" bucket.
 * @typedef {Object} BranchAmount
 * @property {number} [branchId]
 * @property {number} amount
 */

/**
 * Outstanding split by days past due (a charge not yet due is folded into the first bucket).
 * @typedef {Object} AgingBuckets
 * @property {number} days0to30
 * @property {number} days31to60
 * @property {number} days61plus
 */

/**
 * `collected` is money received in the period; `outstanding` and `aging` are a snapshot of now.
 * @typedef {Object} FinanceSummaryResponse
 * @property {string} period                     `yyyy-MM`
 * @property {string} currency
 * @property {number} collected
 * @property {BranchAmount[]} collectedByBranch
 * @property {number} outstanding
 * @property {AgingBuckets} aging
 * @property {BranchAmount[]} outstandingByBranch
 */

export const financeApi = {
  /**
   * @param {{ period?: string, signal?: AbortSignal }} [options]   `period` is `yyyy-MM`, the current month when omitted
   * @returns {Promise<FinanceSummaryResponse>}
   */
  summary: ({ period, signal } = {}) => api.get('/api/finance/summary', { query: { period }, signal }),

  /**
   * Who owes money, biggest first, a page at a time; `minOutstanding` hides small balances.
   * @param {{ branchId?: number, minOutstanding?: number, page?: number, size?: number, signal?: AbortSignal }} [options]
   * @returns {Promise<PageResponse<DebtorResponse>>}
   */
  debtors: ({ branchId, minOutstanding, page = 0, size = 20, signal } = {}) => api.get('/api/finance/debtors', { query: { branchId, minOutstanding, page, size }, signal }),
};
