/**
 * Shapes shared by every controller, named exactly like the backend's Java records so a field is never renamed on the way to
 * the screen. The per-controller modules in this folder add their own `@typedef`s (one per DTO record) next to their calls.
 *
 * Conventions (the catalog's "Conventions" chapter): ids are numbers except notification ids (strings); dates `yyyy-MM-dd`;
 * date-times ISO without a time zone; months `yyyy-MM`; money a 2-decimal number.
 */

/**
 * The paged envelope of every list marked "paged" (`?page=` is 0-based, `?size=` defaults to 20, at most 100). The platform
 * console's lists use the same shape.
 * @template T
 * @typedef {Object} PageResponse
 * @property {T[]} content
 * @property {number} page
 * @property {number} size
 * @property {number} totalElements
 * @property {number} totalPages
 */

/**
 * One line of an audit trail (`AbstractAuditController` in aulara-common).
 * @typedef {Object} AuditEntry
 * @property {number} id
 * @property {number} organizationId
 * @property {number|null} actorUserId
 * @property {string} actorRole
 * @property {string} action
 * @property {string} entityType
 * @property {string} entityId
 * @property {string} summary
 * @property {string|null} reason
 * @property {string} at
 */

/**
 * The audit routes answer with this envelope instead of `PageResponse`: `GET /api/users|organization|academic|sessions|finance/audit`
 * (`?entity`, `?entityId`, `?page`, `?size`).
 * @typedef {Object} AuditPage
 * @property {AuditEntry[]} items
 * @property {number} total
 * @property {number} page
 * @property {number} size
 */

/**
 * One rejected field of a 400 validation error.
 * @typedef {Object} FieldValidationError
 * @property {string} field
 * @property {string} message
 */

/**
 * The error envelope of every non-2xx answer. The JavaScript class `ApiError` (client.js) carries exactly these fields.
 * @typedef {Object} ApiError
 * @property {string} timestamp
 * @property {number} status
 * @property {string} message
 * @property {string} path
 * @property {string|null} code
 * @property {FieldValidationError[]} fieldErrors
 */

/**
 * The 409 `schedule_conflict` answer (session-service): a teacher or a room is double-booked.
 * @typedef {Object} ScheduleConflictResponse
 * @property {number} status
 * @property {string} code  always `schedule_conflict`
 * @property {string} message
 * @property {'TEACHER'|'ROOM'} resource
 * @property {number} resourceId
 * @property {number} conflictingSessionId
 * @property {string} conflictStart
 * @property {string} conflictEnd
 */

/**
 * A `LocalDateTime` as the backend wants it in `?updatedAfter=` and `?from=` / `?to=`: `yyyy-MM-ddTHH:mm:ss`, no time zone.
 * @param {Date|string} value
 * @returns {string}
 */
export function toLocalDateTime(value) {
  if (typeof value === 'string') return value.slice(0, 19);
  const pad = (n) => String(n).padStart(2, '0');
  return `${value.getFullYear()}-${pad(value.getMonth() + 1)}-${pad(value.getDate())}T${pad(value.getHours())}:${pad(value.getMinutes())}:${pad(value.getSeconds())}`;
}

export {};
