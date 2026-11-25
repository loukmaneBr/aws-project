/**
 * Every timestamp the SERVER sets itself — createdAt, updatedAt, markedAt, enrolledAt, issuedAt, correctedAt, flaggedAt, committedAt, paidAt of an invoice, offboardRequestedAt,
 * an audit row's `at`… — is stamped with the containers' clock, which has no time zone: UTC, sent with no offset ("2026-10-10T13:07:27.44214"). A browser reads an offset-less
 * time as LOCAL time, so everything would show an hour out in a center at UTC+1 ("1 hour ago" for a message sent a minute ago). This marks such stamps as UTC, and the screens then
 * show them in the viewer's own time zone.
 *
 * It is applied ONCE, to every JSON answer, in `api/client.js` — no module calls it again — and it rewrites only fields named `at` or ending in `At` holding an offset-less
 * ISO date-time, anywhere in the answer. It is safe to apply twice (a stamp that already ends in Z or an offset is left alone).
 *
 * What it deliberately leaves alone is everything a PERSON enters, which is wall-clock time at the center and must never be converted: a session's `startTime` and `endTime`,
 * a template's `startTime`, an attendance mark's `occurredAt` (excluded BY NAME below, because it does end in `At`), `proposedStartTime`, a schedule conflict's `conflictStart` and `conflictEnd`, a teacher's availability times, and every plain date (a holiday's
 * `date`, a charge's `dueDate`, a plan's `startDate` and `endDate`, a payment's `paidAt`, which is a date). None of those is named `at`/`…At` with a time, so they are untouched.
 * A stamp that is sent BACK to the server (the `updatedAfter` checkpoint) goes without the Z (`toLocalDateTime` in api/types.js), because the server reads it as UTC too.
 */
const OFFSETLESS = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?$/;

/** Named `…At` but not a server stamp: an attendance mark's `occurredAt` is the CENTER's wall-clock time (the client's real mark time), so it is never shifted. */
const WALL_CLOCK = new Set(['occurredAt']);

const isStampField = (key) => !WALL_CLOCK.has(key) && (key === 'at' || key.endsWith('At'));

export function utcStamps(value) {
  if (Array.isArray(value)) return value.map(utcStamps);
  if (value && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).map(([key, entry]) => [key, isStampField(key) && typeof entry === 'string' && OFFSETLESS.test(entry) ? `${entry}Z` : utcStamps(entry)]),
    );
  }
  return value;
}
