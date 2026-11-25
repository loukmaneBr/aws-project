import { useMemo } from 'react';
import { Link } from 'react-router-dom';
import { CalendarCheck, CalendarDays, GraduationCap, Megaphone, Receipt, Ticket } from 'lucide-react';
import { BarsChart } from '@/components/charts/BarsChart';
import { ChartCard } from '@/components/charts/ChartParts';
import { LiveStat } from '@/components/dashboard/LiveStat';
import { Badge } from '@/components/ui/Badge';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { PLAN_STATUS_TONE, planStatusLabel, planTypeLabel, sessionsLeftLabel } from '@/components/plans/labels';
import { useAuth } from '@/hooks/useAuth';
import { useFamilyDashboard } from '@/hooks/useFamilyDashboard';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';
import { ROLES } from '@/utils/constants';

/** A session that is (or was) really happening: a cancelled one, or one that was moved elsewhere, is not a lesson. */
const isLesson = (session) => session.status === 'PLANNED' || session.status === 'COMPLETED';

/**
 * The student's dashboard, and the parent's for the child picked in the top bar. A parent's children are the real links the backend
 * holds (`GET /api/users/parents/{id}/children`); until they have loaded the page waits, if the call failed it says so with a retry,
 * and only a successful answer with no child says there is nobody linked. Grades and assignments are not here: the backend has no
 * endpoint for either.
 */
export default function FamilyDashboard() {
  const { t } = useI18n();
  const { user } = useAuth();
  const { activeChild, childrenLoading, childrenError, reloadChildren } = useTenant();

  if (user.role === ROLES.PARENT) {
    if (!activeChild && childrenError) return <ErrorState error={childrenError} onRetry={reloadChildren} />;
    if (!activeChild && childrenLoading) {
      return (
        <div className="space-y-6" aria-busy="true">
          <Skeleton className="h-20 w-full" />
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {Array.from({ length: 4 }, (_, index) => (
              <Skeleton key={index} className="h-36 w-full rounded-xl" />
            ))}
          </div>
        </div>
      );
    }
    if (!activeChild) return <EmptyState icon={GraduationCap} title={t('dash.family.noLinked', 'No linked students')} />;
    return <ChildDashboard key={activeChild.studentId} studentId={activeChild.studentId} name={activeChild.name} isParent />;
  }
  return <ChildDashboard key={user.apiUserId} studentId={user.apiUserId} name={user.name} isParent={false} />;
}

function ChildDashboard({ studentId, name, isParent }) {
  const { t, formatNumber, formatPercent, formatCurrency, formatDate, relativeTime } = useI18n();
  const { currentSchool } = useTenant();
  const d = useFamilyDashboard(studentId, { isParent });
  const firstName = name.split(' ')[0];
  const time = (iso) => formatDate(iso, { hour: '2-digit', minute: '2-digit' });
  const courseName = (session) => d.names.get(session.courseId)?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: session.courseId });

  const sessionsReady = d.sessions.data !== null && d.sessions.data !== undefined;
  const lessons = useMemo(() => (d.sessions.data ?? []).filter(isLesson).sort((a, b) => a.startTime.localeCompare(b.startTime)), [d.sessions.data]);
  const now = new Date();
  const nowKey = `${d.today}T${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}:00`;
  const nextLesson = lessons.find((session) => session.status === 'PLANNED' && session.startTime >= nowKey);
  const todayLessons = lessons.filter((session) => session.startTime.slice(0, 10) === d.today);
  const later = lessons.filter((session) => session.startTime.slice(0, 10) > d.today && session.status === 'PLANNED');
  const nextDay = later[0]?.startTime.slice(0, 10);
  const shown = todayLessons.length > 0 ? todayLessons : later.filter((session) => session.startTime.slice(0, 10) === nextDay);

  const overdue = d.balance.data?.items.filter((item) => item.status === 'OVERDUE').length ?? 0;
  const attendance = d.attendance.data;
  const attendanceRows = attendance
    ? [
        { name: t('status.present', 'Present'), count: attendance.present },
        { name: t('status.late', 'Late'), count: attendance.late },
        { name: t('status.absent', 'Absent'), count: attendance.absent },
      ]
    : null;
  const plan = d.plan.data;

  return (
    <>
      <PageHeader
        title={isParent ? t('dash.family.parentTitle', "{name}'s overview", { name: firstName }) : t('dash.family.studentTitle', 'Hello, {name}', { name: firstName })}
        description={t('dash.family.subtitleReal', 'Attendance, schedule, plan and payments at {school}.', { school: currentSchool?.name })}
      />

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <LiveStat state={d.courses} label={t('dash.family.courses', 'Courses')} icon={GraduationCap}>
          {(courses) => ({
            value: formatNumber(courses.length),
            caption: courses.length > 0 ? courses.slice(0, 2).map((course) => course.name).join(', ') : t('dash.family.noCourses', 'Not enrolled in a course yet'),
          })}
        </LiveStat>
        <LiveStat state={d.attendance} label={t('dash.family.attendanceRate', 'Attendance')} icon={CalendarCheck} tone="accent-2">
          {(summary) => ({
            value: summary.totalMarked ? formatPercent(summary.attendanceRate * 100, 1) : '—',
            caption: t('myAttendance.allRecorded', '{count} session(s) marked', { count: formatNumber(summary.totalMarked) }),
          })}
        </LiveStat>
        <LiveStat state={d.balance} label={t('dash.family.balance', 'Balance due')} icon={Receipt} tone={overdue ? 'accent-3' : 'accent-1'}>
          {(balance) => ({
            value: formatCurrency(balance.totalOutstanding, balance.currency),
            caption: overdue ? t('dash.family.overdue', '{n} overdue invoice(s)', { n: overdue }) : t('dash.family.upToDate', 'Nothing overdue'),
          })}
        </LiveStat>
        <LiveStat state={{ ...d.sessions, data: sessionsReady ? lessons : null }} label={t('dash.family.nextLesson', 'Next lesson')} icon={CalendarDays} tone="secondary">
          {() => ({
            value: nextLesson ? courseName(nextLesson) : '—',
            caption: nextLesson ? formatDate(nextLesson.startTime, { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : t('dash.family.noneScheduled', 'Nothing scheduled in the next 14 days'),
          })}
        </LiveStat>
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-3">
        <ChartCard
          className="lg:col-span-2"
          title={t('dash.family.attendanceChart', 'Attendance')}
          description={t('dash.family.attendanceChartHint', 'Sessions marked present, late and absent')}
          height={250}
          table={attendanceRows ? { headers: [t('common.status', 'Status'), t('dash.family.sessions', 'Sessions')], rows: attendanceRows.map((row) => [row.name, formatNumber(row.count)]) } : undefined}
        >
          {d.attendance.error ? (
            <ErrorState error={d.attendance.error} onRetry={d.attendance.reload} className="py-8" />
          ) : !attendanceRows ? (
            <Skeleton className="h-full w-full" />
          ) : attendance.totalMarked === 0 ? (
            <EmptyState icon={CalendarCheck} title={t('dash.noAttendance', 'No attendance recorded yet')} />
          ) : (
            <BarsChart wholeNumbers data={attendanceRows} xKey="name" series={[{ key: 'count', label: t('dash.family.sessions', 'Sessions') }]} formatValue={(value) => formatNumber(value)} />
          )}
        </ChartCard>

        <Card>
          <CardHeader
            title={todayLessons.length > 0 || !nextDay ? t('dash.family.today', 'Today') : t('dash.family.nextDay', 'Next lessons')}
            action={
              <Link to="/app/timetable" className="text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
                {t('nav.schedule', 'Schedule')}
              </Link>
            }
          />
          {d.sessions.error ? (
            <ErrorState error={d.sessions.error} onRetry={d.sessions.reload} className="py-6" />
          ) : !sessionsReady ? (
            <Skeleton className="h-24 w-full" />
          ) : shown.length === 0 ? (
            <EmptyState icon={CalendarDays} title={t('dash.family.noLessons', 'No lessons')} className="py-8" />
          ) : (
            <ul className="space-y-3">
              {shown.map((session) => (
                <li key={session.id} className="flex items-center gap-3">
                  <span className="w-12 shrink-0 text-xs font-semibold text-primary-700 dark:text-primary-300" dir="ltr">
                    {time(session.startTime)}
                  </span>
                  <span className="min-w-0 flex-1 truncate rounded-lg bg-slate-50 px-3 py-2 text-sm font-medium text-slate-800">{courseName(session)}</span>
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-2">
        <Card>
          <CardHeader
            title={t('dash.family.plan', 'Plan')}
            action={
              <Link to="/app/my-plans" className="text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
                {t('common.viewAll', 'View all')}
              </Link>
            }
          />
          {d.plan.error ? (
            <ErrorState error={d.plan.error} onRetry={d.plan.reload} className="py-6" />
          ) : d.plan.loading && d.plan.data === null ? (
            <Skeleton className="h-20 w-full" />
          ) : !plan ? (
            <EmptyState icon={Ticket} title={t('dash.family.noPlan', 'No plan yet')} className="py-8" />
          ) : (
            <>
              <p className="mb-3 font-medium text-slate-900">{d.names.get(plan.courseId)?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: plan.courseId })}</p>
              <dl className="grid grid-cols-3 gap-3 text-sm">
                <div>
                  <dt className="text-xs text-slate-500">{planTypeLabel(t, plan.type)}</dt>
                  <dd className="mt-0.5">
                    <Badge tone={PLAN_STATUS_TONE[plan.status] ?? 'neutral'} dot>
                      {planStatusLabel(t, plan.status)}
                    </Badge>
                  </dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">{t('plan.sessions', 'Sessions left')}</dt>
                  <dd className="font-semibold text-slate-900">{sessionsLeftLabel(plan)}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">{t('plan.period', 'Period')}</dt>
                  <dd className="font-semibold text-slate-900" dir="ltr">
                    {formatDate(plan.endDate)}
                  </dd>
                </div>
              </dl>
            </>
          )}
        </Card>

        <Card>
          <CardHeader
            title={t('dash.family.notifications', 'Latest notifications')}
            action={
              <Link to="/app/notifications" className="text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
                {t('common.viewAll', 'View all')}
              </Link>
            }
          />
          {d.news.error ? (
            <ErrorState error={d.news.error} onRetry={d.news.reload} className="py-6" />
          ) : !d.news.data ? (
            <Skeleton className="h-24 w-full" />
          ) : d.news.data.content.length === 0 ? (
            <EmptyState icon={Megaphone} title={t('dash.family.noNews', 'No announcements')} className="py-8" />
          ) : (
            <ul className="space-y-4">
              {d.news.data.content.map((item) => (
                <li key={item.id}>
                  <p className="font-medium text-slate-900">{item.title}</p>
                  <p className="mt-0.5 line-clamp-2 text-sm text-slate-500">{item.message}</p>
                  <p className="mt-1 text-xs text-slate-500">{relativeTime(item.createdAt)}</p>
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </>
  );
}
