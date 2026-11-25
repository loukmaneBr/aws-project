import { api } from './client';

/**
 * ReceiptController (payment-service, `/api/receipts`): the numbered, immutable proof of one payment. The snapshot is frozen when the receipt is issued, so every read is
 * identical for ever. Each function is named exactly like the Java controller method.
 *
 *   issue   POST  /api/receipts        staff holding RECORD_PAYMENT — idempotent: a payment that already has a receipt answers that one
 *   get     GET   /api/receipts/{id}   staff holding RECORD_PAYMENT or VIEW_FINANCE, the adult student the receipt is for, or a guardian of that student
 */

/**
 * @typedef {Object} IssueReceiptRequest
 * @property {number} paymentId
 */

/**
 * @typedef {Object} ReceiptPaymentLine
 * @property {number} paymentId
 * @property {number} studentId
 * @property {number} amount
 * @property {string} method
 * @property {string} paidAt
 */

/**
 * @typedef {Object} ReceiptAllocationLine
 * @property {number} chargeId
 * @property {string} chargeType
 * @property {number} amount
 */

/**
 * The frozen money picture: the payment, how it was applied to charges, and any credit left on the account. No discount reason or internal note appears in it.
 * @typedef {Object} ReceiptSnapshot
 * @property {string} receiptNumber
 * @property {string} issuedAt
 * @property {number} organizationId
 * @property {number} [branchId]
 * @property {ReceiptPaymentLine} payment
 * @property {ReceiptAllocationLine[]} allocations
 * @property {number} allocatedTotal
 * @property {number} unallocatedCredit
 */

/**
 * @typedef {Object} ReceiptResponse
 * @property {number} id
 * @property {string} number
 * @property {number} paymentId
 * @property {number} studentId
 * @property {number} amount
 * @property {number} [branchId]
 * @property {string} issuedAt
 * @property {ReceiptSnapshot} snapshot
 */

export const receiptApi = {
  /**
   * Issues the receipt for a payment (201), or answers the one that already exists.
   * @param {IssueReceiptRequest} request
   * @returns {Promise<ReceiptResponse>}
   */
  issue: (request) => api.post('/api/receipts', { json: request }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<ReceiptResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/receipts/${id}`, { signal }),
};
