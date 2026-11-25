import { api } from './client';

/**
 * PlatformPlanController (organization-service, `/api/platform/plans`): the platform's plan catalog — a plan and its price bands (a band caps active students and
 * teachers and has a monthly and an annual price). Every route needs the platform token; every change is recorded. Each function is named exactly like the Java controller method.
 *
 *   catalog     GET   /api/platform/plans
 *   createBand  POST  /api/platform/plans/{planId}/bands
 *   editBand    PATCH /api/platform/plans/bands/{bandId}            only the fields sent change; a price change applies to the next draft or renewal only
 *   retireBand  POST  /api/platform/plans/bands/{bandId}/retire
 *   setDefault  POST  /api/platform/plans/bands/{bandId}/default    the band new schools start on
 */

/**
 * A price band as the platform console and the pricing surfaces see it.
 * @typedef {Object} PlanBandResponse
 * @property {number} id
 * @property {number} planId
 * @property {string} code
 * @property {number} maxActiveStudents
 * @property {number} maxActiveTeachers
 * @property {number} monthlyPrice
 * @property {number} annualPrice
 * @property {string} currency
 * @property {number} sortOrder
 * @property {boolean} active
 * @property {boolean} isDefault
 */

/**
 * A plan and its bands.
 * @typedef {Object} PlanResponse
 * @property {number} id
 * @property {string} code
 * @property {number} version
 * @property {string} name
 * @property {boolean} active
 * @property {PlanBandResponse[]} bands
 */

/**
 * Prices are data (0.00 is valid).
 * @typedef {Object} CreateBandRequest
 * @property {string} code                        at most 40
 * @property {number} maxActiveStudents           above 0
 * @property {number} monthlyPrice                0 or more
 * @property {number} annualPrice                 0 or more
 * @property {string} currency                    3 letters (an ISO code)
 * @property {number} [sortOrder]
 * @property {number} [maxActiveTeachers]         above 0; default a fifth of the student cap, at least 5
 */

/**
 * Every field optional.
 * @typedef {Object} EditBandRequest
 * @property {number} [maxActiveStudents]
 * @property {number} [monthlyPrice]
 * @property {number} [annualPrice]
 * @property {string} [currency]
 * @property {number} [sortOrder]
 * @property {number} [maxActiveTeachers]
 */

export const platformPlanApi = {
  /**
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PlanResponse[]>}
   */
  catalog: ({ signal } = {}) => api.get('/api/platform/plans', { signal }),

  /**
   * @param {number} planId
   * @param {CreateBandRequest} request
   * @returns {Promise<PlanBandResponse>}
   */
  createBand: (planId, request) => api.post(`/api/platform/plans/${planId}/bands`, { json: request }),

  /**
   * @param {number} bandId
   * @param {EditBandRequest} request
   * @returns {Promise<PlanBandResponse>}
   */
  editBand: (bandId, request) => api.patch(`/api/platform/plans/bands/${bandId}`, { json: request }),

  /**
   * @param {number} bandId
   * @returns {Promise<PlanBandResponse>}
   */
  retireBand: (bandId) => api.post(`/api/platform/plans/bands/${bandId}/retire`),

  /**
   * @param {number} bandId
   * @returns {Promise<PlanBandResponse>}
   */
  setDefault: (bandId) => api.post(`/api/platform/plans/bands/${bandId}/default`),
};
