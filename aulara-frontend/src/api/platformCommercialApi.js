import { api } from './client';

/**
 * PlatformCommercialController (organization-service, `/api/platform/organizations/{organizationId}`): what the platform bills a school — its subscription and its
 * invoices. Every route needs the platform token. Aulara executes no payments: an invoice is PAID only when the operator records that the money arrived. Each function is
 * named exactly like the Java controller method.
 *
 *   subscription    GET  /subscription
 *   assignBand      PUT  /subscription/band            moves the school to another price band
 *   setInterval     PUT  /subscription/interval        MONTHLY | ANNUAL, from the next draft or renewal only
 *   setIntroPrice   POST /subscription/intro-price      a price in force until a date; reason mandatory (audited)
 *   suspend         POST /subscription/suspend         the only road to SUSPENDED (blocks access); reason mandatory
 *   restore         POST /subscription/restore         reason optional
 *   cancel          POST /subscription/cancel          the school left (terminal); reason mandatory
 *   listInvoices    GET  /invoices
 *   draftInvoice    POST /invoices                     the list price comes from the band (or the intro price), never from the client
 *   issueInvoice    POST /invoices/{invoiceId}/issue    DRAFT → ISSUED
 *   markInvoicePaid POST /invoices/{invoiceId}/pay      ISSUED → PAID (a past-due school becomes ACTIVE again)
 *   voidInvoice     POST /invoices/{invoiceId}/void     DRAFT or ISSUED → VOID; reason mandatory
 *
 * `subscription` is not called by a screen: `platformConsoleApi.overview` returns the same `SaasSubscriptionResponse` (its `subscription`) in the call that fills the school's
 * tabs, and each change above answers the refreshed subscription itself.
 */

/**
 * @typedef {Object} AssignBandRequest
 * @property {string} bandCode
 */

/**
 * @typedef {Object} SetIntervalRequest
 * @property {'MONTHLY'|'ANNUAL'} interval
 */

/**
 * @typedef {Object} SetIntroPriceRequest
 * @property {number} price                       0 or more
 * @property {string} until                       `yyyy-MM-dd`
 * @property {string} reason                      not blank, at most 500
 */

/**
 * The stated reason for an action that changes access or voids money.
 * @typedef {Object} ReasonRequest
 * @property {string} reason                      not blank, at most 500
 */

/**
 * A discount is given as a percent OR a fixed amount, and a `discountReason` is then required (checked by the server); with none it is a plain full-price draft.
 * @typedef {Object} DraftInvoiceRequest
 * @property {string} periodStart                 `yyyy-MM-dd`
 * @property {string} periodEnd                   `yyyy-MM-dd`
 * @property {string} [notes]                     at most 500
 * @property {number} [discountPercent]           0–100
 * @property {number} [discountAmount]            0 or more
 * @property {string} [discountReason]            at most 500
 */

const org = (organizationId) => `/api/platform/organizations/${organizationId}`;

export const platformCommercialApi = {
  /**
   * @param {number} organizationId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./tenantOrganizationApi').SaasSubscriptionResponse>}
   */
  subscription: (organizationId, { signal } = {}) => api.get(`${org(organizationId)}/subscription`, { signal }),

  /**
   * @param {number} organizationId
   * @param {string} bandCode
   * @returns {Promise<import('./tenantOrganizationApi').SaasSubscriptionResponse>}
   */
  assignBand: (organizationId, bandCode) => api.put(`${org(organizationId)}/subscription/band`, { json: { bandCode } }),

  /**
   * @param {number} organizationId
   * @param {'MONTHLY'|'ANNUAL'} interval
   * @returns {Promise<import('./tenantOrganizationApi').SaasSubscriptionResponse>}
   */
  setInterval: (organizationId, interval) => api.put(`${org(organizationId)}/subscription/interval`, { json: { interval } }),

  /**
   * @param {number} organizationId
   * @param {SetIntroPriceRequest} request
   * @returns {Promise<import('./tenantOrganizationApi').SaasSubscriptionResponse>}
   */
  setIntroPrice: (organizationId, { price, until, reason }) => api.post(`${org(organizationId)}/subscription/intro-price`, { json: { price, until, reason } }),

  /**
   * @param {number} organizationId
   * @param {string} reason
   * @returns {Promise<import('./tenantOrganizationApi').SaasSubscriptionResponse>}
   */
  suspend: (organizationId, reason) => api.post(`${org(organizationId)}/subscription/suspend`, { json: { reason } }),

  /**
   * @param {number} organizationId
   * @param {string} [reason]
   * @returns {Promise<import('./tenantOrganizationApi').SaasSubscriptionResponse>}
   */
  restore: (organizationId, reason) => api.post(`${org(organizationId)}/subscription/restore`, { json: { reason: reason || undefined } }),

  /**
   * @param {number} organizationId
   * @param {string} reason
   * @returns {Promise<import('./tenantOrganizationApi').SaasSubscriptionResponse>}
   */
  cancel: (organizationId, reason) => api.post(`${org(organizationId)}/subscription/cancel`, { json: { reason } }),

  /**
   * Every invoice of the school, drafts included.
   * @param {number} organizationId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<import('./tenantOrganizationApi').InvoiceResponse[]>}
   */
  listInvoices: (organizationId, { signal } = {}) => api.get(`${org(organizationId)}/invoices`, { signal }),

  /**
   * @param {number} organizationId
   * @param {DraftInvoiceRequest} request
   * @returns {Promise<import('./tenantOrganizationApi').InvoiceResponse>}
   */
  draftInvoice: (organizationId, request) => api.post(`${org(organizationId)}/invoices`, { json: request }),

  /**
   * @param {number} organizationId
   * @param {number} invoiceId
   * @returns {Promise<import('./tenantOrganizationApi').InvoiceResponse>}
   */
  issueInvoice: (organizationId, invoiceId) => api.post(`${org(organizationId)}/invoices/${invoiceId}/issue`),

  /**
   * Records that the money arrived out of band.
   * @param {number} organizationId
   * @param {number} invoiceId
   * @returns {Promise<import('./tenantOrganizationApi').InvoiceResponse>}
   */
  markInvoicePaid: (organizationId, invoiceId) => api.post(`${org(organizationId)}/invoices/${invoiceId}/pay`),

  /**
   * @param {number} organizationId
   * @param {number} invoiceId
   * @param {string} reason
   * @returns {Promise<import('./tenantOrganizationApi').InvoiceResponse>}
   */
  voidInvoice: (organizationId, invoiceId, reason) => api.post(`${org(organizationId)}/invoices/${invoiceId}/void`, { json: { reason } }),
};
