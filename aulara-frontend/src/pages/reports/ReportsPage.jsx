import { useMemo, useState } from 'react';
import { CalendarCheck, ClipboardList, CreditCard, GraduationCap, Lock, MapPin, Repeat, TimerReset, Users } from 'lucide-react';
import { paymentApi } from '@/api/paymentApi';
import { receivablesApi } from '@/api/receivablesApi';
import { subscriptionApi } from '@/api/subscriptionApi';
import { sessionStatsApi } from '@/api/sessionStatsApi';
import { teacherApi } from '@/api/teacherApi';
import { userAdminApi } from '@/api/userAdminApi';
import { userLookupApi } from '@/api/userLookupApi';
import { FinanceSummary } from '@/components/fees/FinanceSummary';
import { monthOf } from '@/components/fees/labels';
import { AsyncView } from '@/components/ui/AsyncView';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Select } from '@/components/ui/Input';
import { PageHeader } from '@/components/ui/PageHeader';
import { StatCard } from '@/components/ui/StatCard';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';
import { useTenant } from '@/hooks/useTenant';
import { addDays, todayISO, weekdayIndex } from '@/utils/dates';
import { apiRoleLabels } from '@/utils/labels';
import { hasCapability, isAdminLevel, isBranchScoped } from '@/utils/permissions';

/**
 * The school's reports, each from the service that owns it, and each shown only when the server lets this person read it:
 *
 *   - RUN_REPORTS: head-counts (user-service /api/users/stats), today's sessions and the change-request queue
 *     (/api/sessions/stats), plans active or about to run out (/api/subscriptions/stats) and teacher workload
 *     (/api/sessions/teachers/load);
 *   - VIEW_FINANCE: what was collected this month (/api/payments/summary) and how many students owe money
 *     (/api/finance/debtors);
 *   - owners and administrators only: the month's finance summary (/api/finance/summary: collected, outstanding, aging).
 *
 * OWNER and ORG_ADMIN hold every capability. None of these answers is split by branch, so a person limited to some branches
 * is told why instead of being shown the whole school's figures. A block the person may not read is not requested at all
 * (no refusal is provoked to fill a card), and the blocks load separately, so one failing never blanks the others.
 */
export default function ReportsPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const { branchScope } = useTenant();
  const isOwnerOrAdmin = isAdminLevel(user);
  const canStats = hasCapability(user, 'RUN_REPORTS');
  const canMoney = hasCapability(user, 'VIEW_FINANCE');

  if (!canStats && !canMoney) {
    return (
      <>
        <PageHeader title={t('reports.title', 'Reports')} />
        <Card>
          <EmptyState icon={Lock} title={t('reports.noAccess', 'Not available to your account')} description={t('reports.noAccessHint', 'Viewing reports needs the "Run reports" or "See finance figures" permission. Ask your school administrator.')} />
        </Card>
      </>
    );
  }

  if (isBranchScoped(user)) {
    const places = branchScope.branches.map((branch) => branch.name).join(', ');
    return (
      <>
        <PageHeader title={t('reports.title', 'Reports')} />
        <Card>
          <EmptyState
            icon={MapPin}
            title={t('reports.branchLimited', 'Reports cover the whole school')}
            description={t('reports.branchLimitedHint', 'Your account is limited to {places}, and the school reports are not split by branch, so none are shown here. Your dashboard shows what is yours.', { places: places || t('reports.yourBranch', 'your branch') })}
          />
        </Card>
      </>
    );
  }

  return <ReportsContent isOwnerOrAdmin={isOwnerOrAdmin} canStats={canStats} canMoney={canMoney} />;
}

function ReportsContent({ isOwnerOrAdmin, canStats, canMoney }) {
  const { t } = useI18n();
  const users = useAsync((signal) => (canStats ? userAdminApi.stats({ signal }) : Promise.resolve(null)), [canStats]);
  const sessions = useAsync((signal) => (canStats ? sessionStatsApi.stats({ signal }) : Promise.resolve(null)), [canStats]);
  const plans = useAsync((signal) => (canStats ? subscriptionApi.stats({ signal }) : Promise.resolve(null)), [canStats]);

  return (
    <>
      <PageHeader title={t('reports.title', 'Reports')} description={t('reports.subtitleSimple', 'How many people, sessions and plans there are, and how the money is going.')} />
      <div className="space-y-6">
        {canStats && (
          <>
            <KeyFigures users={users} sessions={sessions} plans={plans} />
            <div className="grid gap-6 lg:grid-cols-2">
              <HeadCounts users={users} />
              <ExpiringPlans plans={plans} isOwnerOrAdmin={isOwnerOrAdmin} />
            </div>
            <TeacherLoad isOwnerOrAdmin={isOwnerOrAdmin} />
          </>
        )}
        {canMoney && <MoneyReport isOwnerOrAdmin={isOwnerOrAdmin} />}
      </div>
    </>
  );
}

/**
 * The money. Owners and administrators get the month's finance summary (the same block as on Fees & payments); someone who
 * only holds VIEW_FINANCE gets what that capability can read: the month's collected total and how many students owe money.
 */
function MoneyReport({ isOwnerOrAdmin }) {
  const currency = useSchoolCurrency();
  return isOwnerOrAdmin ? <FinanceSummary currency={currency} /> : <FinanceFigures currency={currency} />;
}

function FinanceFigures({ currency }) {
  const { t, formatCurrency, formatNumber, formatDate } = useI18n();
  const month = monthOf(todayISO());
  const collected = useAsync((signal) => paymentApi.summary({ month, signal }), [month]);
  // How many students owe money: the unpaged receivables list (`GET /api/receivables/debtors`), counted; the Fees page browses the paged one.
  const owing = useAsync((signal) => receivablesApi.debtors({ signal }), []);
  const value = (state, pick) => (state.data ? pick(state.data) : state.error ? '—' : '…');

  return (
    <div className="space-y-4">
      <h2 className="text-sm font-semibold text-slate-700">{t('reports.moneyTitle', 'Money')}</h2>
      <div className="grid gap-4 sm:grid-cols-3">
        <StatCard
          label={t('reports.collectedMonth', 'Collected in {month}', { month: formatDate(month + '-01', { month: 'long', year: 'numeric' }) })}
          value={value(collected, (d) => formatCurrency(d.totalCollected, currency))}
          icon={CreditCard}
        />
        <StatCard label={t('reports.paymentCount', 'Payments this month')} value={value(collected, (d) => formatNumber(d.paymentCount))} icon={CreditCard} tone="accent-1" />
        <StatCard label={t('reports.studentsOwing', 'Students who owe money')} value={value(owing, (d) => formatNumber(d.length))} icon={Users} tone="accent-2" />
      </div>
    </div>
  );
}

/** The five numbers every screen wants first. Each card waits for its own service. */
function KeyFigures({ users, sessions, plans }) {
  const { t, formatNumber } = useI18n();
  const value = (state, pick) => (state.data ? formatNumber(pick(state.data)) : state.error ? '—' : '…');

  return (
    <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-5">
      <StatCard label={t('reports.activeStudents', 'Active students')} value={value(users, (d) => d.activeStudents)} icon={GraduationCap} />
      <StatCard label={t('reports.sessionsToday', 'Sessions today')} value={value(sessions, (d) => d.sessionsToday)} icon={CalendarCheck} />
      <StatCard label={t('reports.pendingChangeRequests', 'Pending change requests')} value={value(sessions, (d) => d.pendingChangeRequests)} icon={ClipboardList} tone="secondary" />
      <StatCard label={t('reports.activePlans', 'Active plans')} value={value(plans, (d) => d.activeCount)} icon={Repeat} tone="accent-1" />
      <StatCard label={t('reports.expiringPlans', 'Plans expiring soon')} value={value(plans, (d) => d.expiringSoonCount)} icon={TimerReset} tone="accent-2" />
    </div>
  );
}

function HeadCounts({ users }) {
  const { t, formatNumber } = useI18n();
  const roles = apiRoleLabels(t);
  const ORDER = ['OWNER', 'ORG_ADMIN', 'BRANCH_MANAGER', 'STAFF', 'TEACHER', 'PARENT', 'STUDENT'];

  return (
    <Card>
      <CardHeader title={t('reports.headCounts', 'People by role')} description={t('reports.headCountsHint', 'Every account and record at the school, active or not.')} />
      <AsyncView state={users} rows={4}>
        {(data) => {
          const counts = data.countsByRole ?? {};
          const rows = ORDER.filter((role) => counts[role] !== undefined);
          return rows.length === 0 ? (
            <p className="py-1 text-sm text-slate-500">{t('reports.noPeople', 'Nobody yet.')}</p>
          ) : (
            <ul className="divide-y divide-slate-100">
              {rows.map((role) => (
                <li key={role} className="flex items-center justify-between py-2.5 text-sm">
                  <span className="text-slate-700">{roles[role]}</span>
                  <span className="font-semibold text-slate-900">{formatNumber(counts[role])}</span>
                </li>
              ))}
            </ul>
          );
        }}
      </AsyncView>
    </Card>
  );
}

/** Student names for a few ids — owners/administrators only (the server shows nobody else a person's profile). */
function useStudentNames(ids, enabled) {
  const key = ids.join(',');
  return useAsync(
    async (signal) => {
      if (!enabled || ids.length === 0) return new Map();
      const entries = await Promise.all(ids.map((id) => userLookupApi.getUser(id, { signal }).catch(() => null)));
      return new Map(ids.map((id, index) => [id, entries[index]?.name]));
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [enabled, key],
  );
}

function ExpiringPlans({ plans, isOwnerOrAdmin }) {
  const { t, formatDate } = useI18n();
  const shown = (plans.data?.expiringSoon ?? []).slice(0, 10);
  const names = useStudentNames(shown.map((entry) => entry.studentId), isOwnerOrAdmin);

  return (
    <Card>
      <CardHeader title={t('reports.expiringTitle', 'Plans about to run out')} description={t('reports.expiringHint', 'Students whose plan ends soon or has few sessions left.')} />
      <AsyncView state={plans} rows={4}>
        {(data) =>
          (data.expiringSoon ?? []).length === 0 ? (
            <p className="py-1 text-sm text-slate-500">{t('reports.nothingExpiring', 'No plan is about to run out.')}</p>
          ) : (
            <ul className="divide-y divide-slate-100">
              {shown.map((entry) => (
                <li key={entry.subscriptionId} className="flex flex-wrap items-center justify-between gap-2 py-2.5 text-sm">
                  <span className="font-medium text-slate-900">{names.data?.get(entry.studentId) ?? t('reports.studentNumber', 'Student #{id}', { id: entry.studentId })}</span>
                  <span className="text-slate-600">
                    {entry.endDate ? t('reports.endsOn', 'ends {date}', { date: formatDate(entry.endDate) }) : ''}
                    {entry.endDate && entry.sessionsLeft !== null && entry.sessionsLeft !== undefined ? ' · ' : ''}
                    {entry.sessionsLeft !== null && entry.sessionsLeft !== undefined ? t('reports.sessionsLeft', '{count} sessions left', { count: entry.sessionsLeft }) : ''}
                  </span>
                </li>
              ))}
              {data.expiringSoon.length > shown.length && (
                <li className="py-2.5 text-xs text-slate-500">{t('reports.moreExpiring', '{count} more not shown.', { count: data.expiringSoon.length - shown.length })}</li>
              )}
            </ul>
          )
        }
      </AsyncView>
    </Card>
  );
}

const mondayOf = (iso) => addDays(iso, -weekdayIndex(iso));
const firstOfMonth = (iso) => `${iso.slice(0, 7)}-01`;
const nextMonth = (iso) => {
  const [year, month] = iso.slice(0, 7).split('-').map(Number);
  return month === 12 ? `${year + 1}-01-01` : `${year}-${String(month + 1).padStart(2, '0')}-01`;
};

/** The window the workload is measured over, as the `[from, to)` local date-times the endpoint takes. */
function windowFor(kind) {
  const today = todayISO();
  if (kind === 'month') return { from: `${firstOfMonth(today)}T00:00:00`, to: `${nextMonth(today)}T00:00:00` };
  if (kind === 'nextWeek') return { from: `${addDays(mondayOf(today), 7)}T00:00:00`, to: `${addDays(mondayOf(today), 14)}T00:00:00` };
  return { from: `${mondayOf(today)}T00:00:00`, to: `${addDays(mondayOf(today), 7)}T00:00:00` };
}

function TeacherLoad({ isOwnerOrAdmin }) {
  const { t, formatNumber } = useI18n();
  const [kind, setKind] = useState('week');
  const range = useMemo(() => windowFor(kind), [kind]);
  const load = useAsync((signal) => teacherApi.load({ ...range, signal }), [range.from, range.to]);
  // Only owners/administrators may list teachers; everyone else sees "Teacher #id".
  const teachers = useAsync(
    (signal) => (isOwnerOrAdmin ? userAdminApi.search({ role: 'TEACHER', size: 200, sort: 'name,asc' }, { signal }) : Promise.resolve(null)),
    [isOwnerOrAdmin],
  );
  const nameOf = (id) => teachers.data?.content?.find((teacher) => teacher.id === id)?.name ?? t('reports.teacherNumber', 'Teacher #{id}', { id });
  const hours = (minutes) => formatNumber(Math.round((minutes / 60) * 10) / 10, 1);

  return (
    <Card>
      <CardHeader
        title={t('reports.teacherLoad', 'Teacher workload')}
        description={t('reports.teacherLoadHint', 'Sessions and hours each teacher is scheduled for in the window.')}
        action={
          <Select
            aria-label={t('reports.window', 'Window')}
            value={kind}
            onChange={(event) => setKind(event.target.value)}
            options={[
              { value: 'week', label: t('reports.thisWeek', 'This week') },
              { value: 'nextWeek', label: t('reports.nextWeek', 'Next week') },
              { value: 'month', label: t('reports.thisMonth', 'This month') },
            ]}
            wrapperClassName="w-44"
          />
        }
      />
      <AsyncView state={load} rows={4}>
        {(rows) =>
          rows.length === 0 ? (
            <p className="py-1 text-sm text-slate-500">{t('reports.noLoad', 'No sessions are scheduled in this window.')}</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-start text-sm">
                <caption className="sr-only">{t('reports.teacherLoad', 'Teacher workload')}</caption>
                <thead className="text-[13px] font-semibold text-slate-600">
                  <tr>
                    <th scope="col" className="py-2 pe-3 text-start font-medium">{t('reports.teacher', 'Teacher')}</th>
                    <th scope="col" className="px-3 py-2 text-end font-medium">{t('reports.sessions', 'Sessions')}</th>
                    <th scope="col" className="ps-3 py-2 text-end font-medium">{t('reports.hours', 'Hours')}</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {[...rows]
                    .sort((a, b) => b.totalMinutes - a.totalMinutes)
                    .map((row) => (
                      <tr key={row.teacherUserId}>
                        <td className="py-2.5 pe-3 font-medium text-slate-900">{nameOf(row.teacherUserId)}</td>
                        <td className="px-3 py-2.5 text-end text-slate-700">{formatNumber(row.sessionCount)}</td>
                        <td className="ps-3 py-2.5 text-end text-slate-700">{hours(row.totalMinutes)}</td>
                      </tr>
                    ))}
                </tbody>
              </table>
            </div>
          )
        }
      </AsyncView>
    </Card>
  );
}
