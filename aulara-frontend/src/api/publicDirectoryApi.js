import { api } from './client';

/**
 * PublicDirectoryController (organization-service, `/api/public/schools`): the one open READ surface of the school directory. No token is sent, and the server reads
 * nothing about who is asking. A center appears only when its owner switched "listed" on, the platform has not blocked it, and it is live (trial or active); anything
 * else is a 404 that looks exactly like an unknown slug, so the directory cannot be used to find out which private centers exist.
 * Each function is named exactly like the Java controller method.
 *
 *   list     GET /api/public/schools                  q, city, page (from 0), size (default 20, at most 50)
 *   profile  GET /api/public/schools/{slug}           404 = unknown, private, blocked or not live
 *   forLogin GET /api/public/schools/{slug}/login     404 = unknown or archived
 *
 * A center's pictures (`logoUrl`, `coverUrl`, and each entry of `gallery`) are ABSOLUTE URLs of `PublicMediaController`
 * (`GET /api/public/media/schools/{slug}/{file}`, no token, cached for a year). The pages put them straight into `<img src>`; no script calls that route, and the
 * frontend never builds such a URL itself.
 */

/**
 * A center as the directory and the branded login show it: the complete public whitelist (no numeric id — the `slug` is the identity — and no status, billing or
 * people). `levels` are the values the owner ticked: Kindergarten, Primary, Middle, High, Vocational.
 * @typedef {Object} PublicSchoolSummary
 * @property {string} slug
 * @property {string} name
 * @property {string} [city]
 * @property {string} [timezone]
 * @property {string} [country]
 * @property {string} [tagline]
 * @property {string[]} [levels]
 * @property {string} [theme]
 * @property {string} [brandColor]
 * @property {string} [logoUrl]
 * @property {string} [coverUrl]
 * @property {string} [accentColor]
 */

/**
 * The summary plus the center's own curated public text and gallery.
 * @typedef {Object} PublicSchoolProfile
 * @property {string} slug
 * @property {string} name
 * @property {string} [city]
 * @property {string} [timezone]
 * @property {string} [description]
 * @property {string} [country]
 * @property {string} [tagline]
 * @property {string[]} [levels]
 * @property {string} [theme]
 * @property {string} [brandColor]
 * @property {string} [logoUrl]
 * @property {string} [coverUrl]
 * @property {string[]} [gallery]                 absolute picture URLs
 * @property {string} [address]
 * @property {string} [phone]
 * @property {string} [email]
 * @property {string} [website]
 * @property {number} [foundedYear]
 * @property {string[]} [highlights]
 * @property {string} [accentColor]
 */

/**
 * The directory's own page envelope (not Spring's): `page` starts at 0.
 * @typedef {Object} PublicSchoolPage
 * @property {PublicSchoolSummary[]} content
 * @property {number} page
 * @property {number} size
 * @property {number} totalElements
 * @property {number} totalPages
 */

export const publicDirectoryApi = {
  /**
   * Browse the listed centers, featured ones first and then by name. `q` is a free-text search over name and city; `city` narrows by city; both are optional. The
   * server clamps `size` to 50 (and treats 0 or less as 20), so no caller can ask for the whole registry at once.
   * @param {{ q?: string, city?: string, page?: number, size?: number, signal?: AbortSignal }} [options]
   * @returns {Promise<PublicSchoolPage>}
   */
  list: ({ q, city, page = 0, size = 20, signal } = {}) =>
    api.get('/api/public/schools', { query: { q: q || undefined, city: city || undefined, page, size }, auth: false, signal }),

  /**
   * One listed center's public page. Unknown, private, blocked or not live: a 404 (`isNotFound`).
   * @param {string} slug
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PublicSchoolProfile>}
   */
  profile: (slug, { signal } = {}) => api.get(`/api/public/schools/${encodeURIComponent(slug)}`, { auth: false, signal }),

  /**
   * Finds a center by slug for the sign-in page — unlike the directory, this also finds one that is not listed or is blocked from the directory (its own members must
   * always be able to sign in; a suspended center still resolves so people see the reason at the sign-in attempt). Unknown or archived: a 404.
   * @param {string} slug
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<PublicSchoolSummary>}
   */
  forLogin: (slug, { signal } = {}) => api.get(`/api/public/schools/${encodeURIComponent(slug)}/login`, { auth: false, signal }),
};
