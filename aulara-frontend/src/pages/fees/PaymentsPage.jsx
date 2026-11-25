import { CircleCheck, Receipt, TriangleAlert, Wallet } from 'lucide-react';
import { CHARGE_STATUS_TONE, chargeStatusLabels, chargeTypeLabels } from '@/components/fees/labels';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { PageHeader } from '@/components/ui/PageHeader';
import { PersonCell } from '@/components/ui/PersonCell';
import { StatCard } from '@/components/ui/StatCard';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useFamilyChildren } from '@/hooks/useFamilyChildren';
import { useI18n } from '@/hooks/useI18n';
import { receivablesApi } from '@/api/receivablesApi';

/**
 * What a student owes, or what a parent's children owe (payment-service, `family-balance`): the total still outstanding, any
 * credit on the account, and each charge with its due date and state. The server shows a family exactly this — the student or
 * one of their guardians, a reason-free subset with no discount detail. There is no way to pay from here: the school takes
 * payments at the desk and records them, so this page says so instead of offering a button that would do nothing.
 */
export default function PaymentsPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isParent = user.apiRole === 'PARENT';
  const children = useFamilyChildren();

  return (
    <>
      <PageHeader
        title={t('payments.title', 'Payments')}
        description={isParent ? t('payments.parentHint', "What your children's accounts owe, and how it is made up.") : t('payments.studentHint', 'What your account owes, and how it is made up.')}
      />
      {isParent ? (
        <AsyncView state={children} rows={2}>
          {(rows) =>
            rows.length === 0 ? (
              <Card>
                <EmptyState icon={Receipt} title={t('myCourses.noChildren', 'No children are linked to your account yet.')} />
              </Card>
            ) : (
              <div className="space-y-8">
                {rows.map((child) => (
                  <section key={child.studentId} aria-label={child.name} className="space-y-4">
                    <PersonCell name={child.name} />
                    <FamilyBalance studentId={child.studentId} />
                  </section>
                ))}
              </div>
            )
          }
        </AsyncView>
      ) : (
        <FamilyBalance studentId={user.apiUserId} />
      )}
    </>
  );
}

function FamilyBalance({ studentId }) {
  const { t, formatCurrency, formatDate } = useI18n();
  const balance = useAsync((signal) => receivablesApi.familyBalance(studentId, { signal }), [studentId]);
  const labels = chargeStatusLabels(t);

  return (
    <AsyncView state={balance} rows={2} rowClassName="h-24 w-full">
      {(data) => {
        const items = [...(data.items ?? [])].sort((a, b) => a.dueDate.localeCompare(b.dueDate));
        const owing = Number(data.totalOutstanding) > 0;
        return (
          <>
            <div className="grid gap-4 sm:grid-cols-2">
              <StatCard
                label={t('payments.due', 'Balance due')}
                value={formatCurrency(data.totalOutstanding, data.currency)}
                icon={owing ? TriangleAlert : CircleCheck}
                tone={owing ? 'accent-3' : 'accent-2'}
                caption={owing ? t('payments.owing', 'Still to pay') : t('payments.nothingOwed', 'Nothing owed')}
              />
              <StatCard label={t('fees.credit', 'Credit on account')} value={formatCurrency(data.creditOnAccount, data.currency)} icon={Wallet} tone="accent-1" />
            </div>
            <Card>
              <CardHeader title={t('payments.charges', 'Charges')} description={t('payments.payAtSchool', 'Payments are made at the school, which records them here. Ask the front desk for a receipt.')} />
              {items.length === 0 ? (
                <EmptyState icon={Receipt} title={t('payments.noCharges', 'No charges')} description={t('payments.noChargesHint', 'Nothing has been charged yet.')} />
              ) : (
                <ul className="divide-y divide-slate-100">
                  {items.map((item, index) => (
                    <li key={`${item.type}-${item.dueDate}-${index}`} className="flex flex-wrap items-center justify-between gap-3 py-3">
                      <div className="min-w-0">
                        <p className="font-medium text-slate-900">{chargeTypeLabels(t)[item.type] ?? item.type}</p>
                        <p className="text-xs text-slate-500">{t('fees.dueOn', 'Due {date}', { date: formatDate(item.dueDate) })}</p>
                      </div>
                      <div className="flex flex-wrap items-center justify-end gap-3">
                        <span className="text-end">
                          <span className="block font-semibold text-slate-900">{formatCurrency(item.amount, data.currency)}</span>
                          {Number(item.outstanding) > 0 && Number(item.outstanding) !== Number(item.amount) && (
                            <span className="block text-xs text-warning-700 dark:text-warning-300">{t('payments.left', '{amount} left', { amount: formatCurrency(item.outstanding, data.currency) })}</span>
                          )}
                        </span>
                        <Badge tone={CHARGE_STATUS_TONE[item.status] ?? 'neutral'} dot>
                          {labels[item.status] ?? item.status}
                        </Badge>
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </Card>
          </>
        );
      }}
    </AsyncView>
  );
}
