import { GraduationCap, Users } from 'lucide-react';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { LimitRow } from '@/components/superadmin/SchoolOverviewTab';
import { SubscriptionBadge } from '@/components/superadmin/platformUi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Card, CardHeader } from '@/components/ui/Card';
import { DataTable } from '@/components/ui/DataTable';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { isOwner } from '@/utils/permissions';

const INVOICE_TONE = { ISSUED: 'info', PAID: 'success', VOID: 'danger' };

function Fact({ label, children }) {
  return (
    <div className="flex justify-between gap-4 border-b border-slate-100 py-2.5 text-sm last:border-0">
      <dt className="text-slate-500">{label}</dt>
      <dd className="text-end font-medium text-slate-900">{children ?? '—'}</dd>
    </div>
  );
}

/** The school's plan against its limits — students and teachers used of allowed. OWNER and ORG_ADMIN. */
function UsageCard() {
  const { t } = useI18n();
  const state = useAsync((signal) => tenantOrganizationApi.usage({ signal }), []);
  return (
    <Card>
      <CardHeader title={t('billing.usageTitle', 'Usage')} description={t('billing.usageEnrolledHint', 'Students with an active course enrollment, and teachers, against what your plan allows. Student accounts without an enrollment do not count.')} />
      <AsyncView state={state} rows={2} rowClassName="h-10 w-full">
        {(usage) => (
          <div className="space-y-5">
            <LimitRow icon={GraduationCap} label={t('school.studentsEnrolled', 'Enrolled students')} used={usage.studentsUsed} allowed={usage.studentsAllowed} />
            <LimitRow icon={Users} label={t('school.teachers', 'Teachers')} used={usage.teachersUsed} allowed={usage.teachersAllowed} />
          </div>
        )}
      </AsyncView>
    </Card>
  );
}

/** The plans the school could be on, with its own highlighted. Changing plan is done with Aulara: there is no self-serve switch. */
function PlanMenuCard() {
  const { t, formatCurrency, formatNumber } = useI18n();
  const state = useAsync((signal) => tenantOrganizationApi.plans({ signal }), []);
  return (
    <Card padded={false}>
      <div className="p-5 pb-0 sm:p-6 sm:pb-0">
        <CardHeader title={t('billing.menuTitle', 'Plans')} description={t('billing.menuHint', 'To change your plan, contact Aulara. The new limits apply straight away.')} />
      </div>
      <AsyncView state={state} rows={3} rowClassName="h-12 w-full">
        {(menu) => (
          <DataTable
            caption={t('billing.menuTitle', 'Plans')}
            searchable={false}
            pageSize={10}
            data={menu.bands}
            rowKey="code"
            columns={[
              {
                key: 'code',
                header: t('plans.code', 'Band'),
                render: (row) => (
                  <span className="inline-flex items-center gap-2 font-semibold text-slate-900">
                    {row.code}
                    {row.code === menu.currentBandCode && <Badge tone="primary" dot>{t('billing.current', 'Your plan')}</Badge>}
                  </span>
                ),
              },
              { key: 'maxActiveStudents', header: t('school.students', 'Students'), render: (row) => formatNumber(row.maxActiveStudents) },
              { key: 'maxActiveTeachers', header: t('school.teachers', 'Teachers'), render: (row) => (row.maxActiveTeachers == null ? '—' : formatNumber(row.maxActiveTeachers)) },
              { key: 'monthlyPrice', header: t('plans.monthly', 'Monthly'), render: (row) => formatCurrency(Number(row.monthlyPrice), row.currency) },
              { key: 'annualPrice', header: t('plans.annual', 'Annual'), render: (row) => formatCurrency(Number(row.annualPrice), row.currency) },
            ]}
            className="rounded-none border-0 shadow-none"
          />
        )}
      </AsyncView>
    </Card>
  );
}

/** OWNER only: the subscription itself. */
function PlanCard() {
  const { t, formatDate, formatCurrency } = useI18n();
  const state = useAsync((signal) => tenantOrganizationApi.subscription({ signal }), []);
  return (
    <Card>
      <CardHeader title={t('billing.plan', 'Plan')} description={t('billing.planHint', 'The school’s own subscription to Aulara. What families owe the school is under Fees & payments.')} action={state.data && <SubscriptionBadge status={state.data.status} />} />
      <AsyncView state={state} rows={3} rowClassName="h-8 w-full">
        {(sub) => (
          <dl>
            <Fact label={t('billing.band', 'Band')}>{sub.bandCode}</Fact>
            <Fact label={t('billing.price', 'List price')}>
              {sub.monthlyPrice != null ? `${formatCurrency(Number(sub.monthlyPrice), sub.currency)} ${t('billing.perMonth', '/ month')} · ${formatCurrency(Number(sub.annualPrice), sub.currency)} ${t('billing.perYear', '/ year')}` : null}
            </Fact>
            <Fact label={t('school.billingInterval', 'Billing')}>{sub.billingInterval === 'ANNUAL' ? t('billing.annual', 'Annual') : t('billing.monthly', 'Monthly')}</Fact>
            {sub.introPrice != null && (
              <Fact label={t('billing.introPrice', 'Introductory price')}>
                {formatCurrency(Number(sub.introPrice), sub.currency)}
                {sub.introPriceUntil ? ` ${t('billing.until', 'until')} ${formatDate(sub.introPriceUntil)}` : ''}
              </Fact>
            )}
            {sub.trialEndsAt && sub.status === 'TRIALING' && <Fact label={t('school.trialEnds', 'Trial ends')}>{formatDate(sub.trialEndsAt)}</Fact>}
            <Fact label={t('school.periodEnd', 'Current period ends')}>{sub.periodEnd ? formatDate(sub.periodEnd) : null}</Fact>
          </dl>
        )}
      </AsyncView>
    </Card>
  );
}

/** OWNER only: what the school owes Aulara. Family fees inside the school are a different ledger. */
function InvoicesCard() {
  const { t, formatDate, formatCurrency } = useI18n();
  const state = useAsync((signal) => tenantOrganizationApi.invoices({ signal }), []);
  const status = (row) => ({ ISSUED: t('invoice.issued', 'Issued'), PAID: t('invoice.paid', 'Paid'), VOID: t('invoice.void', 'Void') })[row.status] ?? row.status;
  return (
    <Card padded={false}>
      <div className="p-5 pb-0 sm:p-6 sm:pb-0">
        <CardHeader title={t('billing.invoices', 'Invoices')} description={t('billing.invoicesOwnerHint', 'What your school owes Aulara. Fees your families pay to the school are a separate ledger.')} />
      </div>
      <AsyncView state={state} rows={3} rowClassName="h-12 w-full">
        {(invoices) => (
          <DataTable
            caption={t('billing.invoices', 'Invoices')}
            searchable={false}
            pageSize={8}
            data={invoices}
            emptyTitle={t('billing.noInvoices', 'No invoices yet')}
            columns={[
              { key: 'period', header: t('billing.period', 'Period'), render: (row) => `${formatDate(row.periodStart)} – ${formatDate(row.periodEnd)}` },
              {
                key: 'amount',
                header: t('billing.amount', 'Amount'),
                render: (row) => (
                  <div>
                    <p className="font-medium text-slate-900">{formatCurrency(Number(row.amount), row.currency)}</p>
                    {Number(row.discountAmount) > 0 && (
                      <p className="text-xs text-slate-500">{t('billing.discountLine', 'List {list}, discount {discount}', { list: formatCurrency(Number(row.listAmount), row.currency), discount: formatCurrency(Number(row.discountAmount), row.currency) })}</p>
                    )}
                  </div>
                ),
              },
              { key: 'status', header: t('common.status', 'Status'), render: (row) => <Badge tone={INVOICE_TONE[row.status] ?? 'neutral'} dot>{status(row)}</Badge> },
              { key: 'issuedAt', header: t('billing.issuedOn', 'Issued'), render: (row) => (row.issuedAt ? formatDate(row.issuedAt) : '—') },
              { key: 'paidAt', header: t('billing.paidOn', 'Paid'), render: (row) => (row.paidAt ? formatDate(row.paidAt) : '—') },
              { key: 'notes', header: t('billing.notes', 'Notes'), render: (row) => row.voidReason ? t('billing.voidedBecause', 'Voided: {reason}', { reason: row.voidReason }) : row.notes || '—' },
            ]}
            className="rounded-none border-0 shadow-none"
          />
        )}
      </AsyncView>
    </Card>
  );
}

/**
 * OW-03: plan and billing. The owner sees the subscription, usage, the plan menu and the invoices; an admin sees usage and
 * the plan menu only (the bill is the owner's business — the server refuses the rest).
 */
export function BillingSettingsTab() {
  const { user } = useAuth();
  const owner = isOwner(user);
  return (
    <div className="space-y-6">
      <div className="grid gap-6 lg:grid-cols-2">
        {owner && <PlanCard />}
        <UsageCard />
      </div>
      <PlanMenuCard />
      {owner && <InvoicesCard />}
    </div>
  );
}
