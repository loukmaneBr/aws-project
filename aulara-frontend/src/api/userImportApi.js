import { api } from './client';

/**
 * UserImportController (user-service, `/api/users/imports`): bulk onboarding from a spreadsheet, in two steps — upload gives a preview,
 * nothing is written until `confirm`. Every route is for an OWNER or ORG_ADMIN and works only inside the caller's own center. Each
 * function is named exactly like the Java controller method.
 *
 *   upload    POST  /api/users/imports?type=STAFF|PARENT|STUDENT    multipart `file` (.xlsx or .csv, up to 5 MB and 2000 rows) → 201 preview
 *   get       GET   /api/users/imports/{jobId}                      the preview again, or what became of the job
 *   confirm   POST  /api/users/imports/{jobId}/confirm              creates the valid rows in one transaction (all or nothing)
 *   history   GET   /api/users/imports                              who imported what, when, and how it ended
 */

/**
 * @typedef {'STAFF'|'PARENT'|'STUDENT'} ImportType
 */

/**
 * Row tallies of a preview.
 * @typedef {Object} ImportCounts
 * @property {number} total
 * @property {number} valid
 * @property {number} invalid
 * @property {number} duplicate
 */

/**
 * One parsed row and its verdict. `values` is the cleaned input (name, email, role, phone, subjectArea…) and never a password: imported
 * accounts get a generated one, so each person sets theirs with "Forgot password". `errors` says why an INVALID or DUPLICATE row is skipped.
 * @typedef {Object} ImportRowResult
 * @property {number} rowNumber                1-based row of the file (the header is row 1)
 * @property {'VALID'|'INVALID'|'DUPLICATE'} status
 * @property {Object<string, string>} values
 * @property {string[]} errors
 */

/**
 * The preview an upload returns (and `get` returns again). `status` is `PREVIEWED`, `COMMITTED`, `FAILED` or `EXPIRED`.
 * @typedef {Object} ImportPreviewResponse
 * @property {number} jobId
 * @property {ImportType} type
 * @property {string} filename
 * @property {'PREVIEWED'|'COMMITTED'|'FAILED'|'EXPIRED'} status
 * @property {ImportCounts} counts
 * @property {ImportRowResult[]} rows
 */

/**
 * The outcome of a confirmed import: `status` is `COMMITTED` and `created` / `skipped` count the rows.
 * @typedef {Object} ImportResultResponse
 * @property {number} jobId
 * @property {string} status
 * @property {number} created
 * @property {number} skipped
 * @property {string} message
 */

/**
 * One line of the import history (no row-level personal data).
 * @typedef {Object} ImportJobSummary
 * @property {number} jobId
 * @property {ImportType} type
 * @property {string} filename
 * @property {string} status
 * @property {number} totalRows
 * @property {number} validRows
 * @property {number} createdRows
 * @property {number} uploadedBy
 * @property {string} createdAt
 * @property {string} [committedAt]
 */

export const userImportApi = {
  /**
   * Uploads a spreadsheet and answers its preview (201); nothing is created yet. A missing required column or an unreadable file is a
   * 400 with the reason ("Missing required column 'email'…", "The file is too large (maximum 5 MB)").
   * @param {ImportType} type
   * @param {File} file
   * @returns {Promise<ImportPreviewResponse>}
   */
  upload: (type, file) => {
    const form = new FormData();
    form.append('file', file);
    return api.post('/api/users/imports', { query: { type }, form });
  },

  /**
   * The preview of a job, or what became of it (another center's job is a plain 404).
   * @param {number} jobId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<ImportPreviewResponse>}
   */
  get: (jobId, { signal } = {}) => api.get(`/api/users/imports/${jobId}`, { signal }),

  /**
   * Creates the preview's valid rows together (all or nothing). 409 when the job was already processed; 400 when the commit was rolled back.
   * @param {number} jobId
   * @returns {Promise<ImportResultResponse>}
   */
  confirm: (jobId) => api.post(`/api/users/imports/${jobId}/confirm`),

  /**
   * The center's import history, newest first; `size` is at most 100.
   * @param {{ page?: number, size?: number }} [query]
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PageResponse<ImportJobSummary>>}
   */
  history: ({ page = 0, size = 20 } = {}, { signal } = {}) => api.get('/api/users/imports', { query: { page, size }, signal }),
};
