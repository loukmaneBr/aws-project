import { useAsync } from '@/hooks/useAsync';
import { addDays, todayISO } from '@/utils/dates';
import { sessionApi } from '@/api/sessionApi';

/**
 * The sessions the server lets the caller see between two dates — an administrator everything, a teacher their own, a student
 * their courses', a parent their children's.
 *
 * The server splits time into three scopes (`past` before today, `today`, `upcoming` from tomorrow), each a separate request,
 * so a window asks for exactly the ones it overlaps. The list has no date range: `past` comes back oldest first and the
 * server caps it at 500 rows, which is a server limit this cannot work around.
 */
export function useSessionsBetween(from, to, enabled = true) {
  return useAsync(
    async (signal) => {
      if (!enabled) return [];
      const today = todayISO();
      const scopes = [];
      if (from < today) scopes.push('past');
      if (from <= today && today < to) scopes.push('today');
      if (to > addDays(today, 1)) scopes.push('upcoming');
      const lists = await Promise.all(scopes.map((scope) => sessionApi.list({ scope, signal })));
      const start = `${from}T00:00:00`;
      const end = `${to}T00:00:00`;
      return lists.flat().filter((session) => session.startTime >= start && session.startTime < end);
    },
    [from, to, enabled],
  );
}
