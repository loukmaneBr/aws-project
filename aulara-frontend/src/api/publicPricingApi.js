import { api } from './client';

/**
 * PublicPricingController (organization-service, `/api/public/pricing`): the price list for the marketing page. Open: no token, and it reads only the platform's band
 * catalog (no center's data, no ids). The function is named exactly like the Java controller method.
 *
 *   pricing  GET /api/public/pricing
 */

/**
 * One band as a prospect sees it: the two caps and the two prices. The bands, limits and prices are whatever the platform has set.
 * @typedef {Object} PricingBandResponse
 * @property {string} code
 * @property {number} maxActiveStudents
 * @property {number} maxActiveTeachers
 * @property {number} monthlyPrice
 * @property {number} annualPrice
 * @property {string} currency
 * @property {number} sortOrder
 */

export const publicPricingApi = {
  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PricingBandResponse[]>}
   */
  pricing: ({ signal } = {}) => api.get('/api/public/pricing', { auth: false, signal }),
};
