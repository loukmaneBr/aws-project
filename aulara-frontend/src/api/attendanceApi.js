import { api } from './client';

/**
 * AttendanceController (session-service, `/api`): who attended a session, and a student's attendance record. Each function is named exactly like the Java
 * controller method and sends the Java record's field names.
 *
 *   view      GET   /api/sessions/{sessionId}/attendance                the session's teacher, an owner or administrator, or a MARK_ATTENDANCE holder inside their branch
 *   mark      PUT   /api/sessions/{sessionId}/attendance                the session's teacher or a MARK_ATTENDANCE holder inside their branch (not an admin by role)
 *   submit    POST  /api/sessions/{sessionId}/attendance/submit         same as `mark`; honors `Idempotency-Key`
 *   correct   POST  /api/sessions/{sessionId}/attendance/corrections    OWNER, ORG_ADMIN, STAFF (a teacher and a branch manager are refused)
 *   summary   GET   /api/attendance/students/{studentId}/summary       an owner, administrator, branch manager or front desk, the student, or a guardian
 *   history   GET   /api/attendance/students/{studentId}               same as `summary`
 *
 * What the server refuses on `mark`: a session that is not PLANNED (409, "attendance is read-only"), a time before the session starts (400), a student who is not
 * on the group's roster (400), an `occurredAt` in the future (400) or older than the correction window (409 `op_expired`), and — when the server's strict mode is
 * on — a student with no live plan (403, "Student N has no active subscription"). A refused request writes nothing.
 */

/** @typedef {'PRESENT'|'ABSENT'|'LATE'} AttendanceStatus */

/**
 * `occurredAt` is the client's real mark time (`yyyy-MM-ddTHH:mm:ss`, school clock); absent = the server's time.
 * @typedef {Object} Mark
 * @property {number} studentId
 * @property {AttendanceStatus} status
 * @property {string} [occurredAt]
 */

/**
 * Partial arrays are allowed; the marks sent are upserted and the teacher's other marks stay.
 * @typedef {Object} MarkAttendanceRequest
 * @property {Mark[]} marks                      at least one
 */

/**
 * `reason` is mandatory (at most 500 characters) and stays internal. `correctionId` is the client's operation id: replaying it returns the original correction
 * instead of applying a second one.
 * @typedef {Object} CorrectAttendanceRequest
 * @property {number} studentId
 * @property {AttendanceStatus} newStatus
 * @property {string} reason
 * @property {string} correctionId               a UUID made by the client
 */

/**
 * `status` is absent for a student who has no mark yet.
 * @typedef {Object} AttendanceViewEntry
 * @property {number} studentId
 * @property {string} name
 * @property {AttendanceStatus} [status]
 */

/**
 * The roster merged with the current marks (a correction shows as the effective status) and the live progress counter.
 * @typedef {Object} AttendanceView
 * @property {number} sessionId
 * @property {'PLANNED'|'COMPLETED'|'CANCELLED'|'RESCHEDULED'} sessionStatus
 * @property {number} totalStudents
 * @property {number} markedCount
 * @property {AttendanceViewEntry[]} entries
 */

/**
 * @typedef {Object} CorrectionResponse
 * @property {string} correctionId
 * @property {number} sessionId
 * @property {number} studentId
 * @property {AttendanceStatus} [oldStatus]
 * @property {AttendanceStatus} newStatus
 * @property {string} reason
 * @property {number} correctedByUserId
 * @property {string} correctedAt
 */

/**
 * `attendanceRate` is a 0–1 fraction; PRESENT and LATE count as attended, and a correction moves it.
 * @typedef {Object} AttendanceSummary
 * @property {number} studentId
 * @property {number} present
 * @property {number} absent
 * @property {number} late
 * @property {number} totalMarked
 * @property {number} attendanceRate
 */

/**
 * @typedef {Object} AttendanceHistoryEntry
 * @property {number} sessionId
 * @property {AttendanceStatus} status           the effective status (a correction replaces the original)
 * @property {string} markedAt
 */

export const attendanceApi = {
  /**
   * @param {number} sessionId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<AttendanceView>}
   */
  view: (sessionId, { signal } = {}) => api.get(`/api/sessions/${sessionId}/attendance`, { signal, capability: 'MARK_ATTENDANCE' }),

  /**
   * Upserts the marks sent. Returns the refreshed view.
   * @param {number} sessionId
   * @param {MarkAttendanceRequest} request
   * @returns {Promise<AttendanceView>}
   */
  mark: (sessionId, request) => api.put(`/api/sessions/${sessionId}/attendance`, { json: request, capability: 'MARK_ATTENDANCE' }),

  /**
   * Finalizes the session (it becomes COMPLETED and read-only; unmarked students get no record). `idempotencyKey` is made once per finalize attempt by the
   * caller, so a retry of the same click answers with the first outcome instead of finalizing twice; without one the client makes a fresh key.
   * @param {number} sessionId
   * @param {{ idempotencyKey?: string }} [options]
   * @returns {Promise<AttendanceView>}
   */
  submit: (sessionId, { idempotencyKey } = {}) =>
    api.post(`/api/sessions/${sessionId}/attendance/submit`, { headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined, capability: 'MARK_ATTENDANCE' }),

  /**
   * Appends a correction to a finalized mark (the original is kept). 409 `correction_window_closed: …` once the window has passed, 409 when the mark already
   * has that status, 400 when the student has no record for the session.
   * @param {number} sessionId
   * @param {CorrectAttendanceRequest} request
   * @returns {Promise<CorrectionResponse>}
   */
  correct: (sessionId, request) => api.post(`/api/sessions/${sessionId}/attendance/corrections`, { json: request }),

  /**
   * @param {number} studentId
   * @param {{ signal?: AbortSignal }} [options]
   * @returns {Promise<AttendanceSummary>}
   */
  summary: (studentId, { signal } = {}) => api.get(`/api/attendance/students/${studentId}/summary`, { signal }),

  /**
   * The student's marked outcomes per session, newest first. `updatedAfter` (`yyyy-MM-ddTHH:mm:ss`) answers only the rows changed since, a correction included.
   * @param {number} studentId
   * @param {{ updatedAfter?: string, signal?: AbortSignal }} [options]
   * @returns {Promise<AttendanceHistoryEntry[]>}
   */
  history: (studentId, { updatedAfter, signal } = {}) => api.get(`/api/attendance/students/${studentId}`, { query: { updatedAfter }, signal }),
};
