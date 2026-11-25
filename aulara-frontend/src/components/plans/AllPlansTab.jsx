import { useState } from 'react';
import { ChevronLeft, ChevronRight, Repeat } from 'lucide-react';
import { PLAN_STATUS_TONE, planStatusLabel, planTypeLabel, sessionsLeftLabel } from '@/components/plans/labels';
import { useCourseNames, useUserNames } from '@/components/plans/lookups';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Select } from '@/components/ui/Input';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';
import { subscriptionApi } from '@/api/subscriptionApi';

const PAGE_SIZE = 20;

/**
 * Every plan in the school, newest first, with a filter on its state. Owners and administrators only (the server refuses
 * the list to everyone else). The server cannot filter by student, so finding one student's plans is done from their Fees
 * page; this is the school-wide picture — what has ended, what ends soon, what is running.
 */
export function AllPlansTab() {
  const { t, formatDate, formatCurrency, formatNumber } = useI18n();
  const currency = useSchoolCurrency();
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const plans = useAsync((signal) => subscriptionApi.list({ status, page, size: PAGE_SIZE, signal }), [status, page]);
  const rows = plans.data?.content ?? [];
  const userNames = useUserNames(rows.map((plan) => plan.studentId));
  const courseNames = useCourseNames(rows.map((plan) => plan.courseId));
  const pages = plans.data ? Math.max(1, plans.data.totalPages) : 1;

  return (
    <>
      <div className="mb-4 max-w-xs">
        <Select
          aria-label={t('common.status', 'Status')}
          value={status}
          onChange={(event) => {
            setStatus(event.target.value);
            setPage(0);
          }}
          options={[
            { value: '', label: t('common.all', 'All') },
            { value: 'ACTIVE', label: planStatusLabel(t, 'ACTIVE') },
            { value: 'EXPIRING_SOON', label: planStatusLabel(t, 'EXPIRING_SOON') },
            { value: 'EXPIRED', label: planStatusLabel(t, 'EXPIRED') },
          ]}
        />
      </div>
      <AsyncView state={plans}>
        {(data) =>
          data.content.length === 0 ? (
            <Card>
              <EmptyState icon={Repeat} title={t('studentPlans.noPlans', 'No plans')} description={t('studentPlans.noPlansHint', 'Nothing matches this filter.')} />
            </Card>
          ) : (
            <Card padded={false}>
              <ul className="divide-y divide-slate-100">
                {data.content.map((plan) => (
                  <li key={plan.id} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
                    <div className="min-w-0">
                      <p className="truncate font-medium text-slate-900">{userNames.data?.get(plan.studentId) ?? `#${plan.studentId}`}</p>
                      <p className="truncate text-sm text-slate-600">{courseNames.data?.get(plan.courseId) ?? t('timetable.unknownCourse', 'Course #{id}', { id: plan.courseId })}</p>
                      <p className="text-xs text-slate-500" dir="ltr">
                        {planTypeLabel(t, plan.type)} · {formatDate(plan.startDate)} – {formatDate(plan.endDate)}
                      </p>
                    </div>
                    <div className="flex shrink-0 flex-wrap items-center justify-end gap-x-6 gap-y-1 text-sm">
                      <span className="text-slate-600">
                        {t('plan.sessions', 'Sessions left')}: <span className="font-semibold text-slate-900">{sessionsLeftLabel(plan)}</span>
                      </span>
                      <span className="font-semibold text-slate-900">{formatCurrency(plan.price, currency)}</span>
                      <Badge tone={PLAN_STATUS_TONE[plan.status] ?? 'neutral'} dot>
                        {planStatusLabel(t, plan.status)}
                      </Badge>
                    </div>
                  </li>
                ))}
              </ul>
              <div className="flex items-center justify-between gap-3 border-t border-slate-100 px-4 py-3 text-sm text-slate-600">
                <span>{t('studentPlans.total', '{count} plan(s)', { count: formatNumber(data.totalElements) })}</span>
                <div className="flex items-center gap-2">
                  <Button size="sm" variant="outline" icon={ChevronLeft} disabled={page === 0} onClick={() => setPage((current) => current - 1)} aria-label={t('common.previous', 'Previous')} />
                  <span>{t('audit.page', 'Page {page} of {pages}', { page: page + 1, pages })}</span>
                  <Button size="sm" variant="outline" icon={ChevronRight} disabled={page + 1 >= pages} onClick={() => setPage((current) => current + 1)} aria-label={t('common.next', 'Next')} />
                </div>
              </div>
            </Card>
          )
        }
      </AsyncView>
    </>
  );
}
