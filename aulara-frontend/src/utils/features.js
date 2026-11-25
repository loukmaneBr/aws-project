/**
 * Which parts of the product the backend can serve today. A feature is switched on here only when every endpoint it needs
 * exists in the Spring services — a page is never wired to invented data to look finished.
 *
 *   grades       Gradebook, grade entry, report cards ("Grades", "Grade entry", "My grades").
 *   assignments  Homework set by a teacher ("Assignments").
 *
 * Neither exists server-side: no service (user, course, session, subscription, payment, notification, organization) has a
 * grades or an assignments controller, entity or table (checked in Phase 5; docs/PHASE5_REMAINING_GAPS.md has the detail).
 * When the backend gains them, flip the flag, point the page at the new API, and its navigation entry comes back by itself.
 */
export const FEATURES = {
  grades: false,
  assignments: false,
};

export const isFeatureAvailable = (name) => FEATURES[name] === true;
