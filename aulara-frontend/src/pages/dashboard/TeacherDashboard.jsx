import { useMemo } from 'react';
import { Link } from 'react-router-dom';
import { CalendarDays, CalendarRange, ClipboardCheck, GraduationCap, LayoutGrid } from 'lucide-react';
import { BarsChart } from '@/components/charts/BarsChart';
import { ChartCard } from '@/components/charts/ChartParts';
import { LiveStat } from '@/components/dashboard/LiveStat';
import { QuickActions } from '@/components/dashboard/QuickActions';
import { Badge } from '@/components/ui/Badge';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useTeacherDashboard } from '@/hooks/useTeacherDashboard';
import { addDays } from '@/utils/dates';
import { SESSION_STATUS_TONE, sessionStatusLabels } from '@/utils/labels';

/** A session that is (or was) really happening: a cancelled one, or one that was moved elsewhere, is not a lesson. */
const isLesson = (session) => session.status === 'PLANNED' || session.status === 'COMPLETED';

/**
 * The teacher's dashboard, from the server's own scoping of what a teacher may see (their courses, their sessions). The grade
 * averages and the open assignments of the old design are not here: the backend has no endpoint for grades or assignments.
 */
export default function TeacherDashboard() {
  const { t, formatNumber, formatDate } = useI18n();
  const { user } = useAuth();
  const d = useTeacherDashboard();
  const statuses = sessionStatusLabels(t);

  const lessons = useMemo(() => (d.sessions.data ?? []).filter(isLesson).sort((a, b) => a.startTime.localeCompare(b.startTime)), [d.sessions.data]);
  const todayLessons = lessons.filter((session) => session.startTime.slice(0, 10) === d.today);
  const later = lessons.filter((session) => session.startTime.slice(0, 10) > d.today && session.status === 'PLANNED');
  // Nothing today: show the next day that has lessons instead.
  const nextDay = later[0]?.startTime.slice(0, 10);
  const shown = todayLessons.length > 0 ? todayLessons : later.filter((session) => session.startTime.slice(0, 10) === nextDay);

  const week = useMemo(() => {
    const days = Array.from({ length: 7 }, (_, index) => addDays(d.monday, index));
    const rows = days.map((date) => ({
      date,
      label: formatDate(date, { weekday: 'short' }),
      sessions: lessons.filter((session) => session.startTime.slice(0, 10) === date).length,
    }));
    // Saturday and Sunday are shown only when something is scheduled on them, as on the calendar.
    return rows.filter((row, index) => index < 5 || row.sessions > 0);
  }, [lessons, d.monday, formatDate]);

  const time = (iso) => formatDate(iso, { hour: '2-digit', minute: '2-digit' });
  const courseName = (session) => d.names.get(session.courseId)?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: session.courseId });
  const sessionsReady = d.sessions.data !== null && d.sessions.data !== undefined;

  return (
    <>
      <PageHeader
        title={t('dash.teacher.title', 'Hello, {name}', { name: user.name.split(' ')[0] })}
        description={t('dash.teacher.subtitle', 'Your classes, lessons and to-dos at a glance.')}
      />

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <LiveStat state={d.groups} label={t('dash.teacher.classes', 'My classes')} icon={LayoutGrid}>
          {(groups) => ({ value: formatNumber(groups.length), caption: t('dash.teacher.groupsYouTeach', 'groups you teach') })}
        </LiveStat>
        <LiveStat state={d.students} label={t('dash.teacher.students', 'My students')} icon={GraduationCap} tone="secondary">
          {(students) => ({ value: formatNumber(students.length), caption: t('dash.teacher.acrossClasses', 'across all your classes') })}
        </LiveStat>
        <LiveStat state={{ ...d.sessions, data: sessionsReady ? todayLessons : null }} label={t('dash.teacher.lessonsToday', 'Lessons today')} icon={CalendarDays} tone="accent-1">
          {(list) => ({ value: formatNumber(list.length), caption: formatDate(d.today, { weekday: 'long', day: 'numeric', month: 'long' }) })}
        </LiveStat>
        <LiveStat state={d.stats} label={t('dash.teacher.sessionsWeek', 'Sessions this week')} icon={CalendarRange} tone="accent-2">
          {(stats) => ({ value: formatNumber(stats.sessionsThisWeek), caption: t('dash.teacher.onTimetable', 'on your timetable') })}
        </LiveStat>
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader
            title={
              todayLessons.length > 0 || !nextDay
                ? t('dash.teacher.todaySchedule', "Today's schedule")
                : t('dash.teacher.nextLessons', 'Next lessons — {day}', { day: formatDate(nextDay, { weekday: 'long', day: 'numeric', month: 'long' }) })
            }
            action={
              <Link to="/app/timetable" className="text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
                {t('dash.teacher.fullTimetable', 'Full timetable')}
              </Link>
            }
          />
          {d.sessions.error ? (
            <ErrorState error={d.sessions.error} onRetry={d.sessions.reload} className="py-8" />
          ) : !sessionsReady ? (
            <div className="space-y-3" aria-busy="true">
              {Array.from({ length: 3 }, (_, index) => (
                <Skeleton key={index} className="h-14 w-full" />
              ))}
            </div>
          ) : shown.length === 0 ? (
            <EmptyState icon={CalendarDays} title={t('dash.teacher.noLessons', 'No lessons scheduled')} className="py-8" />
          ) : (
            <ul className="divide-y divide-slate-100">
              {shown.map((session) => (
                <li key={session.id} className="flex items-center gap-4 py-3.5">
                  <div className="w-28 shrink-0 text-sm font-semibold text-primary-700 dark:text-primary-300" dir="ltr">
                    {time(session.startTime)} – {time(session.endTime)}
                  </div>
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-medium text-slate-900">{courseName(session)}</p>
                    {session.status !== 'PLANNED' && (
                      <Badge tone={SESSION_STATUS_TONE[session.status] ?? 'neutral'} dot>
                        {statuses[session.status] ?? session.status}
                      </Badge>
                    )}
                  </div>
                  <Link to="/app/attendance" className="hidden text-sm font-semibold text-primary-700 hover:underline sm:block dark:text-primary-300">
                    {t('nav.attendance', 'Attendance')}
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </Card>

        <QuickActions
          actions={[
            { to: '/app/attendance', icon: ClipboardCheck, label: t('dash.qa.attendance', 'Take attendance') },
            { to: '/app/my-classes', icon: LayoutGrid, label: t('nav.myClasses', 'My classes'), tone: 'secondary' },
            { to: '/app/timetable', icon: CalendarDays, label: t('nav.timetable', 'Timetable'), tone: 'accent-1' },
          ]}
        />
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-2">
        <ChartCard
          title={t('dash.teacher.weekChart', 'Your lessons this week')}
          description={t('dash.teacher.weekChartHint', 'Scheduled and held, by day')}
          height={250}
          table={sessionsReady ? { headers: [t('common.date', 'Date'), t('dash.teacher.lessons', 'Lessons')], rows: week.map((row) => [row.label, formatNumber(row.sessions)]) } : undefined}
        >
          {d.sessions.error ? (
            <ErrorState error={d.sessions.error} onRetry={d.sessions.reload} className="py-8" />
          ) : !sessionsReady ? (
            <Skeleton className="h-full w-full" />
          ) : week.every((row) => row.sessions === 0) ? (
            <EmptyState icon={CalendarDays} title={t('dash.teacher.noLessonsWeek', 'No lessons this week')} />
          ) : (
            <BarsChart wholeNumbers data={week} xKey="label" series={[{ key: 'sessions', label: t('dash.teacher.lessons', 'Lessons') }]} formatValue={(value) => formatNumber(value)} />
          )}
        </ChartCard>

        <Card>
          <CardHeader
            title={t('dash.teacher.upcoming', 'Upcoming lessons')}
            action={
              <Link to="/app/timetable" className="text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
                {t('common.viewAll', 'View all')}
              </Link>
            }
          />
          {d.sessions.error ? (
            <ErrorState error={d.sessions.error} onRetry={d.sessions.reload} className="py-8" />
          ) : !sessionsReady ? (
            <div className="space-y-3" aria-busy="true">
              {Array.from({ length: 3 }, (_, index) => (
                <Skeleton key={index} className="h-12 w-full" />
              ))}
            </div>
          ) : later.length === 0 ? (
            <EmptyState icon={CalendarDays} title={t('dash.teacher.noUpcoming', 'Nothing coming up')} className="py-8" />
          ) : (
            <ul className="divide-y divide-slate-100">
              {later.slice(0, 4).map((session) => (
                <li key={session.id} className="flex items-center justify-between gap-3 py-3">
                  <div className="min-w-0">
                    <p className="truncate font-medium text-slate-900">{courseName(session)}</p>
                    <p className="text-sm text-slate-500" dir="ltr">
                      {formatDate(session.startTime, { weekday: 'short', day: 'numeric', month: 'short' })} · {time(session.startTime)}
                    </p>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </>
  );
}
