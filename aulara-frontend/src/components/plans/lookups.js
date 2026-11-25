import { courseApi } from '@/api/courseApi';
import { subscriptionApi } from '@/api/subscriptionApi';
import { userLookupApi } from '@/api/userLookupApi';
import { useAsync } from '@/hooks/useAsync';

const unique = (ids) => [...new Set(ids.filter(Boolean))];

/**
 * Names for a handful of user ids, as a Map(id → name). Reading a user is for owners and administrators only (the server
 * refuses everyone else), so this is for admin screens; an id that cannot be read is simply missing from the map and the
 * caller falls back to "#id".
 */
export function useUserNames(ids) {
  const list = unique(ids);
  return useAsync(
    async (signal) => {
      const rows = await Promise.all(list.map((id) => userLookupApi.getUser(id, { signal }).then((user) => [id, user.name], () => null)));
      return new Map(rows.filter(Boolean));
    },
    [list.join(',')],
  );
}

/** Course names for a handful of ids, as a Map(id → name) — a course is readable by anyone signed in. */
export function useCourseNames(ids) {
  const list = unique(ids);
  return useAsync(
    async (signal) => {
      const rows = await Promise.all(list.map((id) => courseApi.get(id, { signal }).then((course) => [id, course.name], () => null)));
      return new Map(rows.filter(Boolean));
    },
    [list.join(',')],
  );
}

/**
 * Every plan the center has for one student. The server has no "plans of a student" call (`GET /api/subscriptions` filters by status only, newest first, at most 100 a
 * page), so an owner or administrator's list is read in full: the first page tells how many pages there are, the rest are fetched together, and the student's plans are
 * picked out of all of them. A student's plans can sit on any page, so no page is skipped and nothing is capped.
 */
export async function plansOfStudent(studentId, signal) {
  const first = await subscriptionApi.list({ page: 0, size: 100, signal });
  const rest = await Promise.all(Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, index) => subscriptionApi.list({ page: index + 1, size: 100, signal })));
  return [first, ...rest].flatMap((result) => result.content).filter((plan) => plan.studentId === studentId);
}

export { unique };
