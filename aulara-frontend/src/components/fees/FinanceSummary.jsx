import { useMemo, useState } from 'react';
import { CreditCard, Receipt } from 'lucide-react';
import { financeApi } from '@/api/financeApi';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { monthOf } from '@/components/fees/labels';
import { Card, CardHeader } from '@/components/ui/Card';
import { ErrorState } from '@/components/ui/ErrorState';
import { Input } from '@/components/ui/Input';
import { Skeleton } from '@/components/ui/Skeleton';
import { StatCard } from '@/components/ui/StatCard';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { todayISO } from '@/utils/dates';

/**
 * The school's money for a month (owners and administrators): collected, what is outstanding and how old it is in three
 * bands, and — when the school has branches with their own figures — the split by branch. The month defaults to this one.
 */
export function FinanceSummary({ currency }) {
  const { t, formatCurrency } = useI18n();
  const [period, setPeriod] = useState(monthOf(todayISO()));
  const summary = useAsync((signal) => financeApi.summary({ period, signal }), [period]);
  const campuses = useAsync((signal) => tenantOrganizationApi.branches({ signal }).catch(() => []), []);
  const s = summary.data;
  const money = (value) => formatCurrency(value, s?.currency ?? currency);

  const byCampus = useMemo(() => {
    if (!s) return [];
    const rows = new Map();
    for (const entry of s.collectedByBranch ?? []) rows.set(entry.branchId, { ...rows.get(entry.branchId), collected: entry.amount });
    for (const entry of s.outstandingByBranch ?? []) rows.set(entry.branchId, { ...rows.get(entry.branchId), outstanding: entry.amount });
    return [...rows.entries()].map(([branchId, figures]) => ({ branchId, collected: 0, outstanding: 0, ...figures }));
  }, [s]);
  const campusName = (id) => (id == null ? t('fees.wholeSchool', 'Whole school') : (campuses.data ?? []).find((campus) => campus.id === id)?.name ?? `#${id}`);

  return (
    <div className="mb-6 space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <h2 className="text-sm font-semibold text-slate-700">{t('fees.summaryTitle', 'This month in numbers')}</h2>
        <Input type="month" label={t('fees.period', 'Month')} value={period} max={monthOf(todayISO())} onChange={(event) => event.target.value && setPeriod(event.target.value)} wrapperClassName="w-44" />
      </div>
      {summary.error ? (
        <ErrorState error={summary.error} onRetry={summary.reload} />
      ) : !s ? (
        <Skeleton className="h-28 w-full" />
      ) : (
        <>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-5">
            <StatCard label={t('fees.collected', 'Collected')} value={money(s.collected)} icon={CreditCard} caption={s.period} />
            <StatCard label={t('fees.outstandingTotal', 'Outstanding')} value={money(s.outstanding)} icon={Receipt} tone="accent-2" />
            <StatCard label={t('fees.aging030', '0–30 days')} value={money(s.aging?.days0to30)} tone="accent-1" />
            <StatCard label={t('fees.aging3160', '31–60 days')} value={money(s.aging?.days31to60)} tone="accent-2" />
            <StatCard label={t('fees.aging61', '61+ days')} value={money(s.aging?.days61plus)} tone="accent-3" />
          </div>
          {byCampus.some((row) => row.branchId != null) && (
            <Card>
              <CardHeader title={t('fees.byBranch', 'By branch')} />
              <ul className="divide-y divide-slate-100 text-sm">
                {byCampus.map((row) => (
                  <li key={String(row.branchId)} className="flex flex-wrap items-center justify-between gap-3 py-2">
                    <span className="font-medium text-slate-900">{campusName(row.branchId)}</span>
                    <span className="text-slate-600">
                      {t('fees.collected', 'Collected')}: <span className="font-semibold text-slate-900">{money(row.collected)}</span> · {t('fees.outstandingTotal', 'Outstanding')}: <span className="font-semibold text-slate-900">{money(row.outstanding)}</span>
                    </span>
                  </li>
                ))}
              </ul>
            </Card>
          )}
        </>
      )}
    </div>
  );
}
