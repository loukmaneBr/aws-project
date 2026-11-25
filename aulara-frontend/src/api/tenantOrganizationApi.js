import { api } from './client';


/**
 * TenantOrganizationController (organization-service, `/api/organization`): the center's own view of itself. Everything is scoped to
 * the caller's center by the server; no path names another center. Each function is named exactly like the Java controller method and
 * sends the Java record's field names. Who may call (the server checks every one):
 *
 *   get            GET   /api/organization                any signed-in role
 *   update         PATCH /api/organization                OWNER, ORG_ADMIN (branding fields only while the owner allows it; only the owner
 *                                                         may send `adminsMayEditBranding`)
 *   subscription   GET   /api/organization/subscription   OWNER
 *   invoices       GET   /api/organization/invoices       OWNER
 *   usage          GET   /api/organization/usage          OWNER, ORG_ADMIN
 *   plans          GET   /api/organization/plans          OWNER, ORG_ADMIN
 *   branches       GET   /api/organization/branches       any signed-in role
 *   createBranch   POST  /api/organization/branches       OWNER, ORG_ADMIN
 *   updateBranch   PUT   /api/organization/branches/{id}  OWNER, ORG_ADMIN
 *   export         POST  /api/organization/export         OWNER
 *   offboard       POST  /api/organization/offboard       OWNER
 *
 * The logo, cover and gallery routes of the same path are `schoolMediaApi`. The center's audit trail is Step 12.
 */

/**
 * @typedef {Object} BranchResponse
 * @property {number} id
 * @property {string} name
 * @property {string} [address]
 * @property {boolean} active
 */

/**
 * One gallery photo: its absolute `url` and the stored `file` name (the handle for `schoolMediaApi.removePhoto`).
 * @typedef {Object} GalleryPhoto
 * @property {string} file
 * @property {string} url
 */

/**
 * The center, as its own people see it. The image URLs are absolute and can be used as they are.
 * @typedef {Object} OrganizationResponse
 * @property {number} id
 * @property {string} slug
 * @property {string} name
 * @property {string} timezone
 * @property {string} status                 `PENDING_VERIFICATION|TRIAL|ACTIVE|PAST_DUE|SUSPENDED|ARCHIVED`
 * @property {BranchResponse[]} branches
 * @property {string} createdAt
 * @property {boolean} publicListed          the owner's choice to appear in the public directory
 * @property {string} [publicCity]
 * @property {string} [publicDescription]
 * @property {string} [tagline]
 * @property {string} [publicCountry]
 * @property {string} [publicAddress]
 * @property {string} [publicPhone]
 * @property {string} [publicEmail]
 * @property {string} [publicWebsite]
 * @property {number} [foundedYear]
 * @property {string[]} levels               a subset of Kindergarten, Primary, Middle, High, Vocational
 * @property {string[]} highlights
 * @property {string} [theme]
 * @property {string} [brandColor]
 * @property {string} [logoUrl]
 * @property {string} [coverUrl]
 * @property {GalleryPhoto[]} gallery
 * @property {string} [accentColor]
 * @property {boolean} adminsMayEditBranding
 * @property {boolean} directoryBlocked      the platform hid the center from the directory
 * @property {string} [directoryBlockReason]
 * @property {boolean} directoryFeatured
 * @property {string} signupReview           `NONE|PENDING|APPROVED|REJECTED`
 * @property {string} [offboardRequestedAt]  when the owner asked to leave (absent = never)
 */

/**
 * Every field optional; only what is sent changes. For the text fields a blank string clears. Branding is `theme`, `brandColor`,
 * `accentColor`, `tagline`, `highlights` and `levels`: an ORG_ADMIN who sends ANY of them while the owner has not allowed it gets a 403
 * for the WHOLE request. `adminsMayEditBranding` is the owner's alone.
 * @typedef {Object} UpdateOrganizationRequest
 * @property {string} [name]
 * @property {string} [timezone]
 * @property {boolean} [publicListed]
 * @property {string} [publicCity]
 * @property {string} [publicDescription]
 * @property {string} [tagline]
 * @property {string} [publicCountry]
 * @property {string} [publicAddress]
 * @property {string} [publicPhone]
 * @property {string} [publicEmail]
 * @property {string} [publicWebsite]
 * @property {number} [foundedYear]          1800–2100
 * @property {string[]} [levels]
 * @property {string[]} [highlights]         at most 8
 * @property {string} [theme]                a lowercase preset name; not together with `brandColor`
 * @property {string} [brandColor]           `#rrggbb`
 * @property {string} [accentColor]          `#rrggbb`
 * @property {boolean} [adminsMayEditBranding]
 */

/**
 * The server replaces name, address and `active` together on `updateBranch`, so send all three there.
 * @typedef {Object} BranchRequest
 * @property {string} name                   at most 255 characters; another branch of the center may not share it (409)
 * @property {string} [address]              at most 500 characters
 * @property {boolean} [active]
 */

/**
 * What the center pays Aulara — never a family's lesson plan.
 * @typedef {Object} SaasSubscriptionResponse
 * @property {number} organizationId
 * @property {'TRIALING'|'ACTIVE'|'PAST_DUE'|'SUSPENDED'|'CANCELLED'} status
 * @property {string} [bandCode]
 * @property {number} [maxActiveStudents]
 * @property {number} [maxActiveTeachers]
 * @property {'MONTHLY'|'ANNUAL'} billingInterval
 * @property {number} [monthlyPrice]
 * @property {number} [annualPrice]
 * @property {string} [currency]
 * @property {number} [introPrice]
 * @property {string} [introPriceUntil]      `yyyy-MM-dd`
 * @property {string} [periodStart]
 * @property {string} [periodEnd]
 * @property {string} [trialEndsAt]
 */

/**
 * A record of what the center was billed (drafts are never shown). `PAID` means a human confirmed it.
 * @typedef {Object} InvoiceResponse
 * @property {number} id
 * @property {number} organizationId
 * @property {string} periodStart
 * @property {string} periodEnd
 * @property {number} listAmount
 * @property {number} discountAmount
 * @property {string} [discountReason]
 * @property {number} amount
 * @property {string} currency
 * @property {'DRAFT'|'ISSUED'|'PAID'|'VOID'} status
 * @property {string} [issuedAt]
 * @property {string} [paidAt]
 * @property {string} [notes]
 * @property {string} [voidReason]
 */

/**
 * Active students and teachers used against the plan. An `allowed` is null when the band's cap is unknown, and `teachersUsed` is null when the
 * user service could not be asked.
 * @typedef {Object} UsageResponse
 * @property {number} studentsUsed
 * @property {number} [studentsAllowed]
 * @property {number} [teachersUsed]
 * @property {number} [teachersAllowed]
 */

/**
 * One band of the plan menu.
 * @typedef {Object} PricingBandResponse
 * @property {string} code
 * @property {number} [maxActiveStudents]
 * @property {number} [maxActiveTeachers]
 * @property {number} monthlyPrice
 * @property {number} annualPrice
 * @property {string} currency
 * @property {number} sortOrder
 */

/**
 * The plan menu with where the center is now.
 * @typedef {Object} TenantPlansResponse
 * @property {string} currentBandCode
 * @property {'MONTHLY'|'ANNUAL'} billingInterval
 * @property {number} studentsUsed
 * @property {number} [studentsAllowed]
 * @property {PricingBandResponse[]} bands
 */

export const tenantOrganizationApi = {
  /**
   * The center's own record.
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<OrganizationResponse>}
   */
  get: ({ signal } = {}) => api.get('/api/organization', { signal }),

  /**
   * Edits the profile, public contact, branding and directory choice (only the fields sent). 400 with a rule ("brandColor must be a #rrggbb colour",
   * "Unknown level…") or `fieldErrors`; 403 when an ORG_ADMIN sends a branding field the owner has not allowed, or `adminsMayEditBranding`.
   * @param {UpdateOrganizationRequest} request
   * @returns {Promise<OrganizationResponse>}
   */
  update: (request) => api.patch('/api/organization', { json: request }),

  /**
   * What the owner pays Aulara: band, interval, prices, introductory price, period and trial end.
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<SaasSubscriptionResponse>}
   */
  subscription: ({ signal } = {}) => api.get('/api/organization/subscription', { signal }),

  /**
   * What the center owes Aulara: issued, paid and voided invoices, newest period first.
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<InvoiceResponse[]>}
   */
  invoices: ({ signal } = {}) => api.get('/api/organization/invoices', { signal }),

  /**
   * Students and teachers used against the plan's limits.
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<UsageResponse>}
   */
  usage: ({ signal } = {}) => api.get('/api/organization/usage', { signal }),

  /**
   * The plan menu, with the center's current band and live usage. Changing the plan itself is done with Aulara.
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<TenantPlansResponse>}
   */
  plans: ({ signal } = {}) => api.get('/api/organization/plans', { signal }),

  /**
   * The center's branches (every signed-in role reads them, for the branch filters).
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<BranchResponse[]>}
   */
  branches: ({ signal } = {}) => api.get('/api/organization/branches', { signal }),

  /**
   * Adds a branch (201). A branch is never deleted: closing it (`active: false`) is the only removal.
   * @param {BranchRequest} request
   * @returns {Promise<BranchResponse>}
   */
  createBranch: (request) => api.post('/api/organization/branches', { json: request }),

  /**
   * Replaces a branch's name, address and `active` flag.
   * @param {number} branchId
   * @param {BranchRequest} request
   * @returns {Promise<BranchResponse>}
   */
  updateBranch: (branchId, request) => api.put(`/api/organization/branches/${branchId}`, { json: request }),

  /**
   * The whole center's data as one bundle (a manifest plus every service's rows); audited. Its timestamps are NOT marked as UTC (`rawStamps`): it is the data exactly as the server sent it.
   * @returns {Promise<Object<string, *>>}
   */
  export: () => api.post('/api/organization/export', { rawStamps: true }),

  /**
   * Asks to leave (202). Nothing is deleted: the platform must confirm it, and `offboardRequestedAt` then shows on the center's record. A center that
   * is already archived answers 409.
   * @returns {Promise<void>}
   */
  offboard: () => api.post('/api/organization/offboard'),
};
