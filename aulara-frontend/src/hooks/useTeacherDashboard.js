import { useMemo } from 'react';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useCourseNames } from '@/hooks/useCourseNames';
import { useGroups, useGroupStudents } from '@/hooks/useGroups';
import { useSessionsBetween } from '@/hooks/useSessionsBetween';
import { addDays, mondayOf, todayISO } from '@/utils/dates';
import { sessionStatsApi } from '@/api/sessionStatsApi';

/**
 * What the teacher dashboard shows, all of it scoped by the server to the signed-in teacher:
 *   • their groups (`GET /api/courses?mine=true`, then each course's groups that name them as teacher) and the students in them (each group's `GET /api/groups/{groupId}/roster`);
 *   • their sessions from Monday of this week to two weeks ahead (the server returns only their own), for today, this week's
 *     chart and the next lessons;
 *   • their sessions this week as the server counts them (`GET /api/sessions/my-stats`).
 * Grades and assignments are not here: the backend has no endpoint for either.
 */
export function useTeacherDashboard() {
  const today = todayISO();
  const monday = mondayOf(today);

  const { user } = useAuth();
  const groups = useGroups({ mine: true, teacherId: user.id });
  const active = groups.data ? groups.data.filter((group) => group.status === 'ACTIVE') : null;
  const students = useGroupStudents(active);
  // A session carries its course id: the courses of the teacher's groups name it without another call.
  const courses = useMemo(() => [...new Map((active ?? []).map((group) => [group.courseId, { id: group.courseId, name: group.courseName }])).values()], [groups.data]);
  const sessions = useSessionsBetween(monday, addDays(today, 14));
  const names = useCourseNames(sessions.data, courses);
  const stats = useAsync((signal) => sessionStatsApi.myStats({ signal }), []);

  return { today, monday, groups: { ...groups, data: active }, students: groups.error ? { data: null, error: groups.error, reload: groups.reload } : students, sessions, names, stats };
}
