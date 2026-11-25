import { notificationApi } from '@/api/notificationApi';
import { receivablesApi } from '@/api/receivablesApi';
import { subscriptionApi } from '@/api/subscriptionApi';
import { attendanceApi } from '@/api/attendanceApi';
import { enrollmentApi } from '@/api/enrollmentApi';
import { useAsync } from '@/hooks/useAsync';
import { useCourseNames } from '@/hooks/useCourseNames';
import { useSessionsBetween } from '@/hooks/useSessionsBetween';
import { addDays, todayISO } from '@/utils/dates';

/**
 * What the student (and the parent, for the child picked in the top bar) sees, for one student id, every figure from the endpoint
 * the server lets a student or their guardian read:
 *   • attendance summary — present / absent / late and the rate the server computed;
 *   • the family balance — what is owed, in the currency the server names, and its items;
 *   • active courses;
 *   • the plan (subscription); a 404 there means the student simply has none;
 *   • the latest notifications;
 *   • sessions from today to two weeks ahead. The server scopes the list to the caller — a student's own courses, or ALL of a
 *     parent's children's — so for a parent `courseIds` narrows it to this child's courses.
 * Grades and assignments are not here: the backend has no endpoint for either.
 */
export function useFamilyDashboard(studentId, { isParent }) {
  const today = todayISO();

  const attendance = useAsync((signal) => attendanceApi.summary(studentId, { signal }), [studentId]);
  const balance = useAsync((signal) => receivablesApi.familyBalance(studentId, { signal }), [studentId]);
  const courses = useAsync((signal) => enrollmentApi.coursesOfStudent(studentId, { signal }), [studentId]);
  const plan = useAsync(
    (signal) => subscriptionApi.currentOf(studentId, { signal }).catch((error) => (error?.isNotFound ? null : Promise.reject(error))),
    [studentId],
  );
  const news = useAsync((signal) => notificationApi.list({ size: 3, signal }), []);
  const allSessions = useSessionsBetween(today, addDays(today, 14));

  // Sessions of this child only (a student's list is already their own).
  const sessions = {
    ...allSessions,
    data: allSessions.data && (isParent ? (courses.data ? allSessions.data.filter((session) => courses.data.some((course) => course.id === session.courseId)) : null) : allSessions.data),
  };
  // Names for the courses of the sessions and of the plan.
  const names = useCourseNames([...(sessions.data ?? []), ...(plan.data ? [{ courseId: plan.data.courseId }] : [])], courses.data ?? []);

  return { today, attendance, balance, courses, plan, news, sessions, names };
}
