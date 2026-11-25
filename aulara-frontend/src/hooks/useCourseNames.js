import { useMemo } from 'react';
import { courseApi } from '@/api/courseApi';
import { useAsync } from '@/hooks/useAsync';

/**
 * The names of the courses some sessions belong to (`GET /api/courses/{id}`), as a Map of course id → course. A session carries only
 * its course id; `known` is a list of courses the page already has (a teacher's own, say), so only the missing ones are fetched.
 * A course that cannot be read is simply absent from the map — the caller then shows "Course #id", never a made-up name.
 */
export function useCourseNames(sessions, known = []) {
  const knownById = useMemo(() => new Map(known.map((course) => [course.id, course])), [known]);
  const missing = useMemo(
    () => [...new Set((sessions ?? []).map((session) => session.courseId))].filter((id) => !knownById.has(id)),
    [sessions, knownById],
  );
  const fetched = useAsync(
    async (signal) => {
      const entries = await Promise.all(missing.map((id) => courseApi.get(id, { signal }).catch(() => null)));
      return new Map(entries.filter(Boolean).map((course) => [course.id, course]));
    },
    [missing.join(',')],
  );
  return useMemo(() => new Map([...knownById, ...(fetched.data ?? [])]), [knownById, fetched.data]);
}
