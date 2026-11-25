import { useMemo, useState } from 'react';
import { CalendarDays, Clock } from 'lucide-react';
import { courseApi } from '@/api/courseApi';
import { enrollmentApi } from '@/api/enrollmentApi';
import { calendarRange, CalendarToolbar, SessionCalendar, useSessionsBetween } from '@/components/timetable/calendar';
import { Badge } from '@/components/ui/Badge';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Modal } from '@/components/ui/Modal';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useGroupNames } from '@/hooks/useGroups';
import { useAuth } from '@/hooks/useAuth';
import { useFamilyChildren } from '@/hooks/useFamilyChildren';
import { useI18n } from '@/hooks/useI18n';
import { todayISO } from '@/utils/dates';
import { SESSION_STATUS_TONE, sessionStatusLabels } from '@/utils/labels';

/**
 * A student's calendar, or a parent's calendar of the child picked in the top bar. The server scopes the session list to the
 * caller — a student gets the sessions of the courses they are enrolled in, a parent those of ALL their children's courses —
 * so for a parent the sessions are narrowed here to the courses of the child shown. Rooms and teacher names are not shown:
 * this role is not allowed to read either list.
 */
export function FamilySchedule() {
  const { t, formatDate } = useI18n();
  const { user } = useAuth();
  const isParent = user.apiRole === 'PARENT';
  const [mode, setMode] = useState('month'); // 'month' | 'week'
  const [anchor, setAnchor] = useState(todayISO());
  const [selected, setSelected] = useState(null);
  const { from, to } = calendarRange(mode, anchor);
  const state = useSessionsBetween(from, to);

  const children = useFamilyChildren();
  const child = isParent ? (children.data ?? [])[0] ?? null : null;
  // Which courses the shown child is enrolled in, to keep their sessions and leave their brothers' and sisters' out.
  const childCourses = useAsync(
    async (signal) => (child ? new Set((await enrollmentApi.coursesOfStudent(child.studentId, { signal }).catch(() => [])).map((course) => course.id)) : null),
    [child?.studentId],
  );
  const sessions = useMemo(() => {
    const all = state.data ?? [];
    if (!isParent) return all;
    return childCourses.data ? all.filter((session) => childCourses.data.has(session.courseId)) : [];
  }, [isParent, state.data, childCourses.data]);

  const courseIds = useMemo(() => [...new Set(sessions.map((session) => session.courseId))], [sessions]);
  const courses = useAsync(
    async (signal) => {
      const entries = await Promise.all(courseIds.map((id) => courseApi.get(id, { signal }).catch(() => null)));
      return new Map(courseIds.map((id, index) => [id, entries[index]]));
    },
    [courseIds.join(',')],
  );
  const groupNames = useGroupNames(sessions);
  const courseName = (session) => {
    const course = courses.data?.get(session.courseId)?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: session.courseId });
    const group = groupNames.get(session.groupId)?.name;
    return group ? `${course} · ${group}` : course;
  };

  const statuses = sessionStatusLabels(t);
  const time = (iso) => formatDate(iso, { hour: '2-digit', minute: '2-digit' });
  const loading = (state.loading && state.data === null) || (isParent && childCourses.loading && childCourses.data === null);

  return (
    <>
      <CalendarToolbar mode={mode} onMode={setMode} anchor={anchor} onAnchor={setAnchor} />

      {isParent && children.data && !child ? (
        <Card>
          <EmptyState icon={CalendarDays} title={t('myCourses.noChildren', 'No children are linked to your account yet.')} />
        </Card>
      ) : state.error ? (
        <ErrorState error={state.error} onRetry={state.reload} />
      ) : loading ? (
        <Skeleton className="h-[34rem] w-full" aria-busy="true" />
      ) : (
        <SessionCalendar
          mode={mode}
          anchor={anchor}
          sessions={sessions}
          loading={state.loading}
          title={courseName}
          onSelect={setSelected}
          onPickDay={(date) => {
            setAnchor(date);
            setMode('week');
          }}
        />
      )}

      <Modal
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        size="sm"
        title={selected ? courseName(selected) : ''}
        description={selected ? formatDate(selected.startTime, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }) : undefined}
      >
        {selected && (
          <div className="flex flex-wrap items-center justify-between gap-3">
            <p className="flex items-center gap-2 font-medium text-slate-900" dir="ltr">
              <Clock className="h-4 w-4 text-slate-400" aria-hidden="true" />
              {time(selected.startTime)} – {time(selected.endTime)}
            </p>
            <Badge tone={SESSION_STATUS_TONE[selected.status] ?? 'neutral'} dot>
              {statuses[selected.status] ?? selected.status}
            </Badge>
          </div>
        )}
      </Modal>
    </>
  );
}
