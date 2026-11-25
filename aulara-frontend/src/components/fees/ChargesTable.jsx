import { useState } from 'react';
import { ChevronLeft, ChevronRight, Receipt } from 'lucide-react';
import { ChargeRow } from '@/components/fees/ChargeRow';
import { chargeStatusLabels } from '@/components/fees/labels';
import { useUserNames } from '@/components/plans/lookups';
import { AsyncView } from '@/components/ui/AsyncView';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Select } from '@/components/ui/Input';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { chargeApi } from '@/api/chargeApi';

const PAGE_SIZE = 15;
const SERVER_BROWSE_CAP = 1000;

/**
 * Every charge in the school, by state (VIEW_FINANCE): what is open, partly paid, overdue, paid or voided. The server derives
 * the state in memory from only the 1,000 charges due earliest, so beyond that this is not the whole school; a note says so
 * when the list reaches that size. Opening a row opens that student's balance.
 */
export function ChargesTable({ isOwnerOrAdmin, currency, onSelectStudent }) {
  const { t, formatNumber } = useI18n();
  const [status, setStatus] = useState('OVERDUE');
  const [page, setPage] = useState(0);
  const charges = useAsync((signal) => chargeApi.list({ status: status || undefined, page, size: PAGE_SIZE, signal }), [status, page]);
  const rows = charges.data?.content ?? [];
  const names = useUserNames(isOwnerOrAdmin ? rows.map((charge) => charge.studentId) : []);
  const pages = charges.data ? Math.max(1, charges.data.totalPages) : 1;
  const labels = chargeStatusLabels(t);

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
            { value: 'OVERDUE', label: labels.OVERDUE },
            { value: 'OPEN', label: labels.OPEN },
            { value: 'PARTIAL', label: labels.PARTIAL },
            { value: 'PAID', label: labels.PAID },
            { value: 'VOID', label: labels.VOID },
          ]}
        />
      </div>
      <AsyncView state={charges}>
        {(data) =>
          data.content.length === 0 ? (
            <Card>
              <EmptyState icon={Receipt} title={t('fees.noCharges', 'No charges yet')} description={t('fees.noChargesFilter', 'Nothing matches this filter.')} />
            </Card>
          ) : (
            <Card padded={false}>
              <ul className="divide-y divide-slate-100">
                {data.content.map((charge) => (
                  <ChargeRow
                    key={charge.id}
                    charge={charge}
                    currency={currency}
                    student={names.data?.get(charge.studentId) ?? t('fees.studentId', 'Student #{id}', { id: charge.studentId })}
                    actions={
                      <Button size="sm" variant="ghost" onClick={() => onSelectStudent(charge.studentId)}>
                        {t('fees.openBalance', 'Open')}
                      </Button>
                    }
                  />
                ))}
              </ul>
              <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 px-4 py-3 text-sm text-slate-600">
                <span>
                  {t('fees.chargeCount', '{count} charge(s)', { count: formatNumber(data.totalElements) })}
                  {!status && data.totalElements >= SERVER_BROWSE_CAP && <span className="ms-2 text-warning-700 dark:text-warning-300">{t('fees.browseCap', 'Only the 1,000 charges due earliest are searched.')}</span>}
                </span>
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
