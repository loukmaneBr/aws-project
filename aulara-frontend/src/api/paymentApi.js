import { api } from './client';

/**
 * PaymentController (payment-service, `/api/payments`): money actually received at the desk. A payment is immutable — there is no reverse, edit or void — so the one
 * write carries an `Idempotency-Key`. Each function is named exactly like the Java controller method.
 *
 *   record    POST  /api/payments            staff holding RECORD_PAYMENT
 *   summary   GET   /api/payments/summary    staff holding VIEW_FINANCE
 *   get       GET   /api/payments/{id}       staff holding VIEW_FINANCE
 *   list      GET   /api/payments            staff holding VIEW_FINANCE
 */

/** @typedef {'CASH'|'CARD'|'TRANSFER'} PaymentMethod */

/**
 * A payment is booked against a plan (subscription); the `studentId` must be the plan's own student, or the server answers 400. `paidAt` defaults to today.
 * @typedef {Object} RecordPaymentRequest
 * @property {number} subscriptionId
 * @property {number} studentId
 * @property {number} amount                     at least 0.01
 * @property {PaymentMethod} method
 * @property {string} [paidAt]                   `yyyy-MM-dd`
 * @property {number} [branchId]
 */

/**
 * @typedef {Object} PaymentResponse
 * @property {number} id
 * @property {number} subscriptionId
 * @property {number} studentId
 * @property {number} amount
 * @property {PaymentMethod} method
 * @property {string} paidAt
 * @property {number} recordedByUserId
 * @property {string} updatedAt                  server-clock checkpoint for `updatedAfter`
 */

/**
 * @typedef {Object} PaymentSummaryResponse
 * @property {string} month                      `yyyy-MM`
 * @property {number} totalCollected
 * @property {number} paymentCount
 */

export const paymentApi = {
  /**
   * Records a payment (201). `idempotencyKey` is made once per payment being entered and kept across a retry of the same submit: the server answers a repeat with the
   * first payment instead of recording a second.
   * @param {RecordPaymentRequest} request
   * @param {{ idempotencyKey?: string }} [options]
   * @returns {Promise<PaymentResponse>}
   */
  record: (request, { idempotencyKey } = {}) => api.post('/api/payments', { json: request, headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined }),

  /**
   * What was collected in a month (the current one when omitted).
   * @param {{ month?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<PaymentSummaryResponse>}
   */
  summary: ({ month, signal } = {}) => api.get('/api/payments/summary', { query: { month }, signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PaymentResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/payments/${id}`, { signal }),

  /**
   * Payments, newest first. `from` and `to` are dates; `updatedAfter` (`yyyy-MM-ddTHH:mm:ss`) answers only the rows changed since.
   * @param {{ studentId?: number, from?: string, to?: string, page?: number, size?: number, updatedAfter?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<import('./financeApi').PageResponse<PaymentResponse>>}
   */
  list: ({ studentId, from, to, page = 0, size = 20, updatedAfter, signal } = {}) => api.get('/api/payments', { query: { studentId, from, to, page, size, updatedAfter }, signal }),
};
