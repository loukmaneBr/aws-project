import { useMemo } from 'react';
import { courseApi } from '@/api/courseApi';
import { enrollmentApi } from '@/api/enrollmentApi';
import { groupApi } from '@/api/groupApi';
import { useAsync } from '@/hooks/useAsync';

/**
 * The groups of the school's courses, each with its course's name (`GET /api/courses`, then `GET /api/courses/{courseId}/groups` for every course):
 * the backend has no "all groups" route. `mine` is a TEACHER's view — only the courses they teach a group of, and only those groups. A course whose
 * groups cannot be read leaves out its groups instead of failing the whole list, except when every course failed (then the first error is thrown).
 */
export function useGroups({ mine = false, teacherId, enabled = true } = {}) {
  return useAsync(
    async (signal) => {
      if (!enabled) return [];
      const courses = await courseApi.list({ mine: mine || undefined, signal });
      const results = await Promise.allSettled(courses.map((course) => groupApi.listByCourse(course.id, { signal })));
      if (courses.length > 0 && results.every((result) => result.status === 'rejected')) throw results[0].reason;
      return courses.flatMap((course, index) =>
        results[index].status === 'fulfilled'
          ? results[index].value.filter((group) => teacherId == null || group.teacherId === teacherId).map((group) => ({ ...group, courseName: course.name }))
          : [],
      );
    },
    [mine, teacherId, enabled],
  );
}

/**
 * The students in the given groups (`GET /api/groups/{groupId}/roster` for each, which the server allows a teacher for their own groups), as one list of
 * distinct students. `null` until `groups` are known. A roster that is refused counts as empty.
 */
export function useGroupStudents(groups) {
  const key = (groups ?? []).map((group) => group.id).join(',');
  return useAsync(
    async (signal) => {
      if (!groups) return null;
      const rosters = await Promise.all(groups.map((group) => enrollmentApi.roster(group.id, { signal }).catch((error) => (error?.name === 'AbortError' ? Promise.reject(error) : []))));
      const byId = new Map();
      rosters.flat().forEach((entry) => byId.set(entry.studentId, entry));
      return [...byId.values()];
    },
    [key, groups === null],
  );
}

/**
 * The groups some sessions belong to (`GET /api/groups/{id}`, open to every signed-in role), as a Map of group id → group. A session carries only its `groupId`
 * (and `courseId`); `known` is a list of groups the page already has, so only the missing ones are fetched. A group that cannot be read is simply absent
 * from the map — the caller then leaves the group name out, never makes one up.
 */
export function useGroupNames(sessions, known = []) {
  const knownById = useMemo(() => new Map(known.map((group) => [group.id, group])), [known]);
  const missing = useMemo(() => [...new Set((sessions ?? []).map((session) => session.groupId).filter(Boolean))].filter((id) => !knownById.has(id)), [sessions, knownById]);
  const fetched = useAsync(
    async (signal) => {
      const entries = await Promise.all(missing.map((id) => groupApi.get(id, { signal }).catch(() => null)));
      return new Map(entries.filter(Boolean).map((group) => [group.id, group]));
    },
    [missing.join(',')],
  );
  return useMemo(() => new Map([...knownById, ...(fetched.data ?? [])]), [knownById, fetched.data]);
}
