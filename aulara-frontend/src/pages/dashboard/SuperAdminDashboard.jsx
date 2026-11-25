import { useMemo, useState } from 'react';
import { AlertTriangle, Building2, CreditCard, GraduationCap, Inbox, Info, Plus, Users, Wallet } from 'lucide-react';
import { Link } from 'react-router-dom';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { ChartCard } from '@/components/charts/ChartParts';
import { DonutChart } from '@/components/charts/DonutChart';
import { TrendChart } from '@/components/charts/TrendChart';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { alertText as describeAlert } from '@/components/superadmin/platformUi';
import { PageHeader } from '@/components/ui/PageHeader';
import { StatCard } from '@/components/ui/StatCard';
import { Tabs } from '@/components/ui/Tabs';
import { seriesColor } from '@/theme/chartTheme';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { refreshPlatformAlerts, usePlatformAlerts } from '@/hooks/usePlatformAlerts';
import { useI18n } from '@/hooks/useI18n';

const ALERT_TONE = { danger: 'danger', warning: 'warning', info: 'info' };

/** Super Admin home: the platform in numbers, straight from the API — nothing is estimated in the browser. */
export default function SuperAdminDashboard() {
  const { t, formatNumber, formatCurrency, formatDate, formatMonth } = useI18n();
  const { user } = useAuth();
  const [metric, setMetric] = useState('total');
  // The platform statistics are the same answer the notification bell already keeps fresh, so they are shared rather than asked for twice.
  const shared = usePlatformAlerts();
  const stats = useMemo(
    () => ({ data: shared.stats, error: shared.stats ? null : shared.error, loading: shared.loading, reload: refreshPlatformAlerts }),
    [shared.stats, shared.error, shared.loading],
  );
  const growth = useAsync((signal) => platformConsoleApi.growth(12, { signal }), []);

  const alertText = (alert) => describeAlert(alert, t);

  const firstName = (user?.name ?? '').split(' ')[0] || (user?.email ?? '');

  return (
    <>
      <PageHeader
        title={t('dash.super.title', 'Platform overview')}
        description={t('dash.super.subtitle', 'Welcome back, {name}. Here is how the network is doing.', { name: firstName })}
        actions={
          <Button variant="cta" icon={Plus} to="/app/schools?new=1">
            {t('schools.add', 'Add school')}
          </Button>
        }
      />

      <AsyncView state={stats} rows={3} rowClassName="h-32 w-full">
        {(s) => {
          const slices = Object.entries(s.schoolsByBand).map(([band, count], index) => ({ name: band, value: count, color: seriesColor(index) }));
          const subscribed = slices.reduce((sum, slice) => sum + slice.value, 0);
          const live = (s.schoolsByStatus.ACTIVE ?? 0) + (s.schoolsByStatus.TRIAL ?? 0);
          return (
            <>
              <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
                <StatCard label={t('dash.super.totalSchools', 'Total schools')} value={formatNumber(s.schools)} icon={Building2} caption={t('dash.super.live', '{count} live · {trial} on trial', { count: formatNumber(s.schoolsByStatus.ACTIVE ?? 0), trial: formatNumber(s.schoolsByStatus.TRIAL ?? 0) })} />
                <StatCard label={t('dash.super.totalUsers', 'Total users')} value={s.usersTotal == null ? '—' : formatNumber(s.usersTotal)} icon={Users} tone="secondary" caption={s.teachersTotal == null ? undefined : t('dash.super.teachersCount', '{count} teachers', { count: formatNumber(s.teachersTotal) })} />
                <StatCard label={t('dash.super.enrolled', 'Enrolled students')} value={formatNumber(s.studentsTotal)} icon={GraduationCap} tone="accent-1" caption={t('dash.super.acrossSchools', 'across {count} schools', { count: formatNumber(live) })} />
                <StatCard label={t('dash.super.mrr', 'Monthly revenue')} value={formatCurrency(Number(s.monthlyRecurringRevenue ?? 0), s.currency)} icon={Wallet} tone="accent-2" caption={t('dash.super.mrrHint', 'from active subscriptions')} />
              </div>

              <div className="mt-6 grid gap-6 lg:grid-cols-3">
                <AsyncView state={growth} rows={1} rowClassName="h-72 w-full">
                  {(points) => {
                    const data = points.map((point) => ({ ...point, label: formatMonth(`${point.month}-01`) }));
                    const series = metric === 'total' ? [{ key: 'totalSchools', label: t('dash.super.totalSchools', 'Total schools') }] : [{ key: 'newSchools', label: t('dash.super.newSchools', 'New schools') }];
                    return (
                      <ChartCard
                        className="lg:col-span-2"
                        title={t('dash.super.growth', 'Platform growth')}
                        description={t('dash.super.growthReal', 'Schools per month, last 12 months')}
                        actions={
                          <Tabs
                            variant="pills"
                            label={t('dash.super.metric', 'Metric')}
                            value={metric}
                            onChange={setMetric}
                            tabs={[{ id: 'total', label: t('dash.super.totalSchools', 'Total schools') }, { id: 'new', label: t('dash.super.newSchools', 'New schools') }]}
                          />
                        }
                        table={{ headers: [t('common.month', 'Month'), t('dash.super.newSchools', 'New schools'), t('dash.super.totalSchools', 'Total schools')], rows: data.map((p) => [p.label, formatNumber(p.newSchools), formatNumber(p.totalSchools)]) }}
                      >
                        <TrendChart data={data} xKey="label" series={series} formatValue={(value) => formatNumber(value)} />
                      </ChartCard>
                    );
                  }}
                </AsyncView>

                <ChartCard
                  title={t('dash.super.planMix', 'Schools by plan')}
                  description={t('dash.super.planMixHint', 'Every school, by its plan band')}
                  legend={slices.map((slice) => ({ label: slice.name, color: slice.color, value: formatNumber(slice.value) }))}
                  height={200}
                >
                  <DonutChart data={slices} centerValue={formatNumber(subscribed)} centerLabel={t('dash.super.schools', 'Schools')} />
                </ChartCard>
              </div>

              <div className="mt-6 grid gap-6 lg:grid-cols-3">
                <Card className="lg:col-span-2">
                  <CardHeader title={t('dash.super.alerts', 'Needs attention')} description={s.alerts.length ? undefined : t('dash.super.allClear', 'Nothing needs attention right now.')} />
                  {s.alerts.length > 0 && (
                    <ul className="divide-y divide-slate-100">
                      {s.alerts.map((alert, index) => (
                        <li key={`${alert.kind}-${alert.organizationId}-${index}`} className="flex items-center justify-between gap-3 py-3 text-sm">
                          <span className="flex min-w-0 items-center gap-3">
                            {alert.severity === 'info' ? <Info className="h-4 w-4 shrink-0 text-info-600" aria-hidden="true" /> : <AlertTriangle className={`h-4 w-4 shrink-0 ${alert.severity === 'danger' ? 'text-danger-600' : 'text-warning-600'}`} aria-hidden="true" />}
                            <span className="min-w-0">
                              <Link to={`/app/schools/${alert.organizationId}`} className="font-medium text-slate-900 hover:text-primary-700 hover:underline" dir="ltr">{alert.slug}</Link>
                              <span className="block truncate text-slate-500">{alertText(alert)}</span>
                            </span>
                          </span>
                          <span className="flex shrink-0 items-center gap-2">
                            <Badge tone={ALERT_TONE[alert.severity] ?? 'neutral'}>{formatDate(alert.since)}</Badge>
                          </span>
                        </li>
                      ))}
                    </ul>
                  )}
                </Card>

                <Card>
                  <CardHeader title={t('dash.super.queue', 'Queues')} />
                  <ul className="space-y-3 text-sm">
                    <li className="flex items-center justify-between gap-3">
                      <Link to="/app/signups" className="inline-flex items-center gap-2 text-slate-700 hover:text-primary-700">
                        <Inbox className="h-4 w-4 text-slate-400" aria-hidden="true" />
                        {t('dash.super.pendingSignups', 'Signups to review')}
                      </Link>
                      <Badge tone={s.pendingReview ? 'warning' : 'neutral'}>{formatNumber(s.pendingReview)}</Badge>
                    </li>
                    <li className="flex items-center justify-between gap-3">
                      <Link to="/app/schools?status=SUSPENDED" className="inline-flex items-center gap-2 text-slate-700 hover:text-primary-700">
                        <CreditCard className="h-4 w-4 text-slate-400" aria-hidden="true" />
                        {t('dash.super.suspended', 'Suspended schools')}
                      </Link>
                      <Badge tone={s.schoolsByStatus.SUSPENDED ? 'danger' : 'neutral'}>{formatNumber(s.schoolsByStatus.SUSPENDED ?? 0)}</Badge>
                    </li>
                    <li className="flex items-center justify-between gap-3">
                      <span className="inline-flex items-center gap-2 text-slate-700">
                        <Building2 className="h-4 w-4 text-slate-400" aria-hidden="true" />
                        {t('dash.super.leaving', 'Asked to leave')}
                      </span>
                      <Badge tone={s.offboardingRequests ? 'warning' : 'neutral'}>{formatNumber(s.offboardingRequests)}</Badge>
                    </li>
                    <li className="flex items-center justify-between gap-3">
                      <span className="inline-flex items-center gap-2 text-slate-700">
                        <Inbox className="h-4 w-4 text-slate-400" aria-hidden="true" />
                        {t('dash.super.unverified', 'Unverified signups')}
                      </span>
                      <Badge>{formatNumber(s.unverifiedSignups)}</Badge>
                    </li>
                  </ul>
                </Card>
              </div>
            </>
          );
        }}
      </AsyncView>
    </>
  );
}
