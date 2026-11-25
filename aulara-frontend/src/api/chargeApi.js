import { api } from './client';

/**
 * ChargeController (payment-service, `/api/charges`): what a family owes — a charge is a receivable (registration, tuition, a pack…). A charge is never edited and
 * never deleted: a mistake is voided (a compensating entry that keeps the history). Each function is named exactly like the Java controller method and sends the
 * Java record's field names. "Staff" below means an owner, administrator, branch manager or front desk member (a role check, or the capability as well).
 *
 *   create       POST  /api/charges                     staff holding RECORD_PAYMENT
 *   createPlan   POST  /api/charges/installment-plan    staff holding RECORD_PAYMENT
 *   list         GET   /api/charges                     staff holding VIEW_FINANCE
 *   get          GET   /api/charges/{id}                staff holding VIEW_FINANCE
 *   voidCharge   POST  /api/charges/{id}/void           OWNER, ORG_ADMIN only (a reason is required)
 *   allocate     POST  /api/charges/{id}/allocations    OWNER, ORG_ADMIN only
 */

/** @typedef {'REGISTRATION'|'TUITION'|'PACK'|'OTHER'} ChargeType */
/** @typedef {'OPEN'|'PARTIAL'|'PAID'|'OVERDUE'|'VOID'} ChargeStatus */
/** @typedef {'WEEKLY'|'MONTHLY'} InstallmentCadence */

/**
 * `discountAmount` (default 0, at most `amount`) is applied at issue time; its reason stays internal and is never shown to a family. `currency` defaults to the
 * center's.
 * @typedef {Object} CreateChargeRequest
 * @property {number} studentId
 * @property {ChargeType} type
 * @property {number} amount                     at least 0.01
 * @property {number} [discountAmount]
 * @property {string} [discountReason]
 * @property {string} [currency]
 * @property {string} dueDate                    `yyyy-MM-dd`
 * @property {number} [branchId]
 */

/**
 * Makes `installmentCount` charges whose amounts add up exactly to `totalAmount` (the last one takes the rounding remainder). A plan has no discount: lower the total.
 * @typedef {Object} CreateInstallmentPlanRequest
 * @property {number} studentId
 * @property {ChargeType} type
 * @property {number} totalAmount
 * @property {number} installmentCount           1 to 24
 * @property {string} firstDueDate
 * @property {InstallmentCadence} cadence
 * @property {string} [currency]
 * @property {number} [branchId]
 */

/**
 * @typedef {Object} VoidChargeRequest
 * @property {string} reason                     required, not blank
 */

/**
 * @typedef {Object} AllocateRequest
 * @property {number} paymentId
 * @property {number} amount                     at least 0.01
 */

/**
 * The staff view of a charge: `payable` is `amount − discountAmount`; `status` is derived (never stored) except VOID; `covered` and `outstanding` come from the
 * allocations.
 * @typedef {Object} ChargeResponse
 * @property {number} id
 * @property {number} studentId
 * @property {ChargeType} type
 * @property {number} amount
 * @property {number} [discountAmount]
 * @property {string} [discountReason]
 * @property {number} payable
 * @property {string} currency
 * @property {string} dueDate
 * @property {ChargeStatus} status
 * @property {number} covered
 * @property {number} outstanding
 * @property {boolean} voided
 * @property {string} [voidReason]
 * @property {number} [installmentPlanId]
 * @property {number} [installmentNumber]
 * @property {number} createdByUserId
 * @property {string} createdAt
 * @property {string} updatedAt
 * @property {number} version
 */

/**
 * One row of the allocation ledger: a signed amount, and the row it reverses if any.
 * @typedef {Object} AllocationResponse
 * @property {number} id
 * @property {number} paymentId
 * @property {number} chargeId
 * @property {number} amount
 * @property {number} [reversesAllocationId]
 * @property {string} createdAt
 */

export const chargeApi = {
  /**
   * @param {CreateChargeRequest} request
   * @returns {Promise<ChargeResponse>}
   */
  create: (request) => api.post('/api/charges', { json: request }),

  /**
   * @param {CreateInstallmentPlanRequest} request
   * @returns {Promise<ChargeResponse[]>}
   */
  createPlan: (request) => api.post('/api/charges/installment-plan', { json: request }),

  /**
   * Charges filtered by student, state and overdue-ness, a page at a time. Without a `studentId` the server looks only at the 1,000 charges due earliest and filters in
   * memory, so a center-wide list is incomplete beyond that — a server limit.
   * @param {{ studentId?: number, status?: ChargeStatus, overdue?: boolean, page?: number, size?: number, signal?: AbortSignal }} [options]
   * @returns {Promise<import('./financeApi').PageResponse<ChargeResponse>>}
   */
  list: ({ studentId, status, overdue, page = 0, size = 20, signal } = {}) => api.get('/api/charges', { query: { studentId, status, overdue, page, size }, signal }),

  /**
   * @param {number} id
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<ChargeResponse>}
   */
  get: (id, { signal } = {}) => api.get(`/api/charges/${id}`, { signal }),

  /**
   * Voids a charge (a compensating entry, with the reason on the finance history).
   * @param {number} id
   * @param {VoidChargeRequest} request
   * @returns {Promise<ChargeResponse>}
   */
  voidCharge: (id, request) => api.post(`/api/charges/${id}/void`, { json: request }),

  /**
   * Puts part of a payment on this charge by hand (201). The payment must be the same student's, a void charge cannot receive money, and the amount cannot exceed what the
   * payment has left or what the charge still needs; the server says which.
   * @param {number} id
   * @param {AllocateRequest} request
   * @returns {Promise<AllocationResponse>}
   */
  allocate: (id, request) => api.post(`/api/charges/${id}/allocations`, { json: request }),
};
