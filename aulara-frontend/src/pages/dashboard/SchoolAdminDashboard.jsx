import { useMemo } from 'react';
import { Link } from 'react-router-dom';
import { CalendarDays, ClipboardCheck, GraduationCap, Hourglass, Layers, Megaphone, Plus, Receipt, Ticket, TicketX, UserPlus, UserRound, UserRoundCheck } from 'lucide-react';
import { BarsChart } from '@/components/charts/BarsChart';
import { ChartCard } from '@/components/charts/ChartParts';
import { DonutChart } from '@/components/charts/DonutChart';
import { ActivityFeed } from '@/components/dashboard/ActivityFeed';
import { LiveStat } from '@/components/dashboard/LiveStat';
import { QuickActions } from '@/components/dashboard/QuickActions';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { seriesColor } from '@/theme/chartTheme';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';
import { useSchoolDashboard } from '@/hooks/useSchoolDashboard';
import { useTenant } from '@/hooks/useTenant';
import { addDays, todayISO } from '@/utils/dates';
import { hasCapability, isAdminLevel } from '@/utils/permissions';

/**
 * The dashboard of whoever runs the school: owner, administrator, branch manager, front desk. Every figure is read from the
 * backend (see `useSchoolDashboard` for what each comes from and why a person limited to branches gets different sources);
 * a figure someone may not read is not shown, and one that failed to load says so instead of showing zero. The attendance rate
 * and its trend are not here: the backend has no school-wide attendance statistic (only a per-student one).
 */
export default function SchoolAdminDashboard() {
  const { t, formatNumber, formatCurrency, formatDate } = useI18n();
  const { user } = useAuth();
  const { currentSchool } = useTenant();
  const d = useSchoolDashboard(user);
  // An owner or administrator's money card already carries its currency (the finance summary); only staff reading the payments summary need it looked up.
  const fallbackCurrency = useSchoolCurrency({ enabled: !d.admin && d.viewFinance });
  const mayManagePeople = isAdminLevel(user);

  // Sessions today, and the next fourteen days for the chart (a session that is cancelled or rescheduled is not happening).
  const todayKey = useMemo(() => todayISO(), []);
  const sessionsToday = d.sessions.data?.filter((session) => session.startTime.slice(0, 10) === todayKey);
  const sessionsChart = useMemo(
    () =>
      d.sessions.data
        ? Array.from({ length: 14 }, (_, index) => addDays(todayKey, index)).map((date) => ({
            label: formatDate(date, { day: 'numeric', month: 'short' }),
            sessions: d.sessions.data.filter((session) => session.status === 'PLANNED' && session.startTime.slice(0, 10) === date).length,
          }))
        : null,
    [d.sessions.data, todayKey, formatDate],
  );
  const scheduled = sessionsChart?.reduce((sum, day) => sum + day.sessions, 0) ?? 0;

  // Enrolments in the active courses: the total, and the courses with the most students (the rest grouped) for the donut.
  const activeCourses = d.courses.data?.filter((course) => course.status === 'ACTIVE');
  const enrolments = activeCourses?.reduce((sum, course) => sum + course.enrolledCount, 0);
  const byCourse = activeCourses
    ? (() => {
        const sorted = [...activeCourses].filter((course) => course.enrolledCount > 0).sort((a, b) => b.enrolledCount - a.enrolledCount);
        const top = sorted.slice(0, 5).map((course, index) => ({ name: course.name, value: course.enrolledCount, color: seriesColor(index) }));
        const rest = sorted.slice(5).reduce((sum, course) => sum + course.enrolledCount, 0);
        return rest > 0 ? [...top, { name: t('dash.school.otherCourses', 'Other courses'), value: rest, color: seriesColor(5) }] : top;
      })()
    : null;

  const money = d.money.data;
  const currency = money?.currency ?? fallbackCurrency;
  const period = money?.period ?? money?.month; // 'YYYY-MM', as the server names it
  const month = period ? formatDate(`${period}-01`, { month: 'long', year: 'numeric' }) : '';
  const late = money?.kind === 'summary' ? Number(money.aging.days31to60) + Number(money.aging.days61plus) : null;

  const quickActions = [
    { to: '/app/users', icon: UserPlus, label: t('dash.qa.addStudent', 'Add student') },
    ...(mayManagePeople
      ? [
          { to: '/app/teachers', icon: UserRound, label: t('dash.qa.addTeacher', 'Add teacher'), tone: 'secondary' },
          { to: '/app/notifications', icon: Megaphone, label: t('dash.qa.announce', 'Announcement'), tone: 'accent-3' },
        ]
      : []),
    ...(hasCapability(user, 'RECORD_PAYMENT') || hasCapability(user, 'VIEW_FINANCE')
      ? [{ to: '/app/fees', icon: Receipt, label: t('dash.qa.fees', 'Fees and payments'), tone: 'accent-2' }]
      : []),
    ...(hasCapability(user, 'MANAGE_ENROLLMENTS') ? [{ to: '/app/enrollment', icon: UserRoundCheck, label: t('dash.qa.enrollment', 'Enrollment'), tone: 'secondary' }] : []),
  ];

  return (
    <>
      <PageHeader
        title={t('dash.school.title', 'Welcome back, {name}', { name: user.name.split(' ')[0] })}
        description={t('dash.school.subtitle', "Here's what is happening at {school} today.", { school: currentSchool?.name })}
        actions={
          <>
            {hasCapability(user, 'MARK_ATTENDANCE') && (
              <Button variant="secondary" icon={ClipboardCheck} to="/app/attendance">
                {t('dash.school.takeAttendance', 'Take attendance')}
              </Button>
            )}
            <Button icon={Plus} to="/app/users">
              {t('dash.school.addStudent', 'Add student')}
            </Button>
          </>
        }
      />

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {d.reports ? (
          <LiveStat state={d.userStats} label={t('dash.school.students', 'Students')} icon={GraduationCap}>
            {(stats) => ({
              value: formatNumber(stats.activeStudents),
              caption: t('dash.school.onRecord', '{count} on record', { count: formatNumber(stats.countsByRole.STUDENT) }),
            })}
          </LiveStat>
        ) : (
          <LiveStat state={d.courses} label={t('dash.school.enrolments', 'Enrolments')} icon={GraduationCap}>
            {() => ({ value: formatNumber(enrolments), caption: t('dash.school.inCourses', 'in {count} active courses', { count: formatNumber(activeCourses.length) }) })}
          </LiveStat>
        )}
        {d.reports && (
          <LiveStat state={d.userStats} label={t('dash.school.teachers', 'Teachers')} icon={UserRound} tone="secondary">
            {(stats) => ({ value: formatNumber(stats.countsByRole.TEACHER), caption: t('dash.school.teachersOnRecord', 'on record') })}
          </LiveStat>
        )}
        <LiveStat state={d.courses} label={t('dash.school.courses', 'Courses')} icon={Layers} tone="accent-1">
          {() => ({
            value: formatNumber(activeCourses.length),
            caption: t('dash.school.enrolmentsCount', '{count} enrolments', { count: formatNumber(enrolments) }),
          })}
        </LiveStat>
        <LiveStat state={{ ...d.sessions, data: sessionsToday }} label={t('dash.school.sessionsToday', 'Sessions today')} icon={CalendarDays} tone="accent-2">
          {(list) => {
            const cancelled = list.filter((session) => session.status === 'CANCELLED').length;
            return {
              value: formatNumber(list.length),
              caption: cancelled ? t('dash.school.cancelledToday', '{count} cancelled', { count: cancelled }) : formatDate(todayKey, { weekday: 'long', day: 'numeric', month: 'long' }),
            };
          }}
        </LiveStat>
      </div>

      {(d.reports || d.decide) && (
        <div className="mt-4 grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
          {d.reports && (
            <>
              <LiveStat state={d.plans} label={t('dash.school.activePlans', 'Active plans')} icon={Ticket}>
                {(plans) => ({ value: formatNumber(plans.activeCount), caption: t('dash.school.plansHint', 'student plans in force') })}
              </LiveStat>
              <LiveStat state={d.plans} label={t('dash.school.expiringPlans', 'Plans expiring soon')} icon={TicketX} tone="accent-3">
                {(plans) => ({ value: formatNumber(plans.expiringSoonCount), caption: t('dash.school.expiringHint', 'close to their end or last session') })}
              </LiveStat>
            </>
          )}
          <LiveStat state={d.pending} label={t('dash.school.pendingRequests', 'Change requests')} icon={Hourglass} tone="secondary">
            {(pending) => ({ value: formatNumber(pending.count), caption: t('dash.school.pendingHint', 'waiting for a decision') })}
          </LiveStat>
        </div>
      )}

      <div className="mt-6 grid gap-6 lg:grid-cols-3">
        <ChartCard
          className="lg:col-span-2"
          title={t('dash.school.sessionsChart', 'Sessions, next 14 days')}
          description={sessionsChart ? t('dash.school.sessionsScheduled', '{count} scheduled', { count: formatNumber(scheduled) }) : undefined}
          table={sessionsChart ? { headers: [t('common.date', 'Date'), t('dash.school.sessions', 'Sessions')], rows: sessionsChart.map((day) => [day.label, formatNumber(day.sessions)]) } : undefined}
        >
          {d.sessions.error ? (
            <ErrorState error={d.sessions.error} onRetry={d.sessions.reload} className="py-8" />
          ) : !sessionsChart ? (
            <Skeleton className="h-full w-full" />
          ) : scheduled === 0 ? (
            <EmptyState icon={CalendarDays} title={t('dash.noSessions', 'No sessions scheduled')} description={t('dash.noSessionsHint', 'Sessions made from your weekly templates will appear here.')} />
          ) : (
            <BarsChart wholeNumbers data={sessionsChart} xKey="label" series={[{ key: 'sessions', label: t('dash.school.sessions', 'Sessions') }]} formatValue={(value) => formatNumber(value)} />
          )}
        </ChartCard>

        <Card>
          <CardHeader title={t('dash.school.byCourse', 'Enrolments by course')} />
          {d.courses.error ? (
            <ErrorState error={d.courses.error} onRetry={d.courses.reload} className="py-8" />
          ) : !d.courses.data ? (
            <Skeleton className="h-44 w-full" />
          ) : enrolments > 0 ? (
            <>
              <div className="h-44">
                <DonutChart data={byCourse} centerValue={formatNumber(enrolments)} centerLabel={t('dash.school.enrolments', 'Enrolments')} />
              </div>
              <ul className="mt-5 space-y-2.5">
                {byCourse.map((level) => (
                  <li key={level.name} className="flex items-center justify-between gap-3 text-sm">
                    <span className="flex items-center gap-2.5 text-slate-600">
                      <span className="h-2.5 w-2.5 rounded-full" style={{ backgroundColor: level.color }} aria-hidden="true" />
                      {level.name}
                    </span>
                    <span className="font-semibold text-slate-900">{formatNumber(level.value)}</span>
                  </li>
                ))}
              </ul>
            </>
          ) : (
            <EmptyState icon={GraduationCap} title={t('dash.noEnrolments', 'No enrolments yet')} description={t('dash.noEnrolmentsHint', 'Enrol students in a course to see them here.')} className="py-10" />
          )}
        </Card>
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-3">
        {d.admin && <ActivityFeed state={d.activity} className="lg:col-span-2" />}
        <div className={d.admin ? 'space-y-6' : 'space-y-6 lg:col-span-3'}>
          <QuickActions actions={quickActions} />
          {(d.admin || d.viewFinance) && (
            <Card>
              <CardHeader
                title={t('dash.school.fees', 'Fees collected')}
                action={
                  <Link to="/app/fees" className="text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
                    {t('common.viewAll', 'View all')}
                  </Link>
                }
              />
              {d.money.error ? (
                <ErrorState error={d.money.error} onRetry={d.money.reload} className="py-6" />
              ) : !money ? (
                <Skeleton className="h-28 w-full" />
              ) : (
                <>
                  <p className="text-3xl font-semibold tracking-tight text-slate-900">{formatCurrency(money.kind === 'summary' ? money.collected : money.totalCollected, currency)}</p>
                  <p className="mt-1 text-sm text-slate-500">
                    {money.kind === 'summary'
                      ? t('dash.school.feesMonth', 'collected in {month}', { month })
                      : t('dash.school.paymentsMonth', '{count} payment(s) in {month}', { count: formatNumber(money.paymentCount), month })}
                  </p>
                  {money.kind === 'summary' && (
                    <dl className="mt-4 grid grid-cols-2 gap-3 text-sm">
                      <div>
                        <dt className="text-slate-500">{t('dash.school.outstanding', 'Outstanding')}</dt>
                        <dd className="font-semibold text-slate-900">{formatCurrency(money.outstanding, currency)}</dd>
                      </div>
                      <div>
                        <dt className="text-slate-500">{t('dash.school.late30', 'Over 30 days late')}</dt>
                        <dd className="font-semibold text-danger-700 dark:text-danger-300">{formatCurrency(late, currency)}</dd>
                      </div>
                    </dl>
                  )}
                </>
              )}
            </Card>
          )}
        </div>
      </div>
    </>
  );
}
