import { api } from './client';

/**
 * ReceivablesController (payment-service, `/api/receivables`): what a student owes, derived from the charges and the allocations, never stored. Each function is named
 * exactly like the Java controller method.
 *
 *   balance         GET  /api/receivables/students/{studentId}/balance          staff holding VIEW_FINANCE — the full picture, voided charges and discounts included
 *   familyBalance   GET  /api/receivables/students/{studentId}/family-balance   staff holding VIEW_FINANCE, the adult student themselves, or a guardian — a reason-free subset
 *   debtors         GET  /api/receivables/debtors                               staff holding VIEW_FINANCE — every student who owes, in one list
 */

/**
 * `netBalance` is `outstanding − creditOnAccount`: positive means the family owes, negative means credit.
 * @typedef {Object} StudentBalanceResponse
 * @property {number} studentId
 * @property {string} currency
 * @property {number} totalPayable
 * @property {number} totalPaid
 * @property {number} outstanding
 * @property {number} creditOnAccount
 * @property {number} netBalance
 * @property {import('./chargeApi').ChargeResponse[]} charges
 */

/**
 * What a family may see: no discount, no discount reason, no voided history; `amount` is the net payable.
 * @typedef {Object} FamilyBalanceItem
 * @property {import('./chargeApi').ChargeType} type
 * @property {number} amount
 * @property {string} dueDate
 * @property {import('./chargeApi').ChargeStatus} status
 * @property {number} outstanding
 */

/**
 * @typedef {Object} FamilyBalanceResponse
 * @property {number} studentId
 * @property {string} currency
 * @property {number} totalOutstanding
 * @property {number} creditOnAccount
 * @property {FamilyBalanceItem[]} items
 */

export const receivablesApi = {
  /**
   * @param {number} studentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<StudentBalanceResponse>}
   */
  balance: (studentId, { signal } = {}) => api.get(`/api/receivables/students/${studentId}/balance`, { signal }),

  /**
   * @param {number} studentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<FamilyBalanceResponse>}
   */
  familyBalance: (studentId, { signal } = {}) => api.get(`/api/receivables/students/${studentId}/family-balance`, { signal }),

  /**
   * Every student with something outstanding and the amount (not paged — `financeApi.debtors` is the paged, filterable one).
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./financeApi').DebtorResponse[]>}
   */
  debtors: ({ signal } = {}) => api.get('/api/receivables/debtors', { signal }),
};
