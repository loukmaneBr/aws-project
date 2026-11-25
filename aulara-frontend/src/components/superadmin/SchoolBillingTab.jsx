import { useState } from 'react';
import { Ban, BadgeDollarSign, CalendarSync, CheckCircle2, FilePlus2, RotateCcw, Send, XCircle } from 'lucide-react';
import { platformCommercialApi } from '@/api/platformCommercialApi';
import { platformPlanApi } from '@/api/platformPlanApi';
import { SubscriptionBadge, UsedOfAllowed } from '@/components/superadmin/platformUi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { DataTable } from '@/components/ui/DataTable';
import { Input, Select, Textarea } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { ReasonDialog } from '@/components/ui/ReasonDialog';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

const INVOICE_TONE = { DRAFT: 'neutral', ISSUED: 'info', PAID: 'success', VOID: 'danger' };
const isoToday = () => new Date().toISOString().slice(0, 10);
const plusYear = (iso) => {
  const date = new Date(`${iso}T00:00:00`);
  date.setFullYear(date.getFullYear() + 1);
  return date.toISOString().slice(0, 10);
};

/** A modal with one async action; keeps the dialog open and shows the server's message on failure. */
function ActionModal({ open, onClose, title, description, submitLabel, onSubmit, children, size = 'md' }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const run = async (event) => {
    event?.preventDefault();
    setBusy(true);
    setError('');
    try {
      await onSubmit();
      onClose();
    } catch (failure) {
      setError(failure?.message ?? t('error.title', 'We could not complete that. Please try again.'));
    } finally {
      setBusy(false);
    }
  };
  return (
    <Modal
      open={open}
      onClose={busy ? undefined : onClose}
      size={size}
      title={title}
      description={description}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button onClick={run} loading={busy}>
            {submitLabel}
          </Button>
        </>
      }
    >
      <form onSubmit={run} noValidate className="space-y-4">
        {error && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {error}
          </p>
        )}
        {children}
      </form>
    </Modal>
  );
}

/** PA-13 / PA-14 / PA-15 / PA-16: plan, limits, billing cadence, introductory price, subscription decisions and invoices. */
export function SchoolBillingTab({ overview, onChanged }) {
  const { t, formatDate, formatCurrency } = useI18n();
  const toast = useToast();
  const org = overview.organization;
  const { subscription: sub, usage } = overview;
  const plans = useAsync((signal) => platformPlanApi.catalog({ signal }), []);
  const invoices = useAsync((signal) => platformCommercialApi.listInvoices(org.id, { signal }), [org.id]);
  const [dialog, setDialog] = useState(null);
  const [bandCode, setBandCode] = useState('');
  const [cadence, setCadence] = useState('ANNUAL');
  const [intro, setIntro] = useState({ price: '', until: '', reason: '' });
  const [invoice, setInvoice] = useState({ periodStart: isoToday(), periodEnd: plusYear(isoToday()), notes: '', discountKind: 'none', discountValue: '', discountReason: '' });
  const [voiding, setVoiding] = useState(null);

  const close = () => setDialog(null);
  const done = (message) => {
    toast.success(message);
    onChanged();
    invoices.reload();
  };
  const bands = (plans.data ?? []).flatMap((plan) => plan.bands ?? []).filter((band) => band.active || band.code === sub?.bandCode);

  const money = (amount, currency) => formatCurrency(Number(amount ?? 0), currency ?? sub?.currency ?? 'DZD');

  const submitInvoice = async () => {
    const percent = invoice.discountKind === 'percent' ? Number(invoice.discountValue) : undefined;
    const fixed = invoice.discountKind === 'fixed' ? Number(invoice.discountValue) : undefined;
    await platformCommercialApi.draftInvoice(org.id, {
      periodStart: invoice.periodStart,
      periodEnd: invoice.periodEnd,
      notes: invoice.notes || undefined,
      discountPercent: percent,
      discountAmount: fixed,
      discountReason: invoice.discountKind === 'none' ? undefined : invoice.discountReason,
    });
    done(t('billing.invoiceDrafted', 'Invoice drafted.'));
  };

  const invoiceActions = (row) => {
    const actions = [];
    if (row.status === 'DRAFT') actions.push({ label: t('billing.issue', 'Issue'), icon: Send, onClick: () => run(() => platformCommercialApi.issueInvoice(org.id, row.id), t('billing.issued', 'Invoice issued.')) });
    if (row.status === 'ISSUED') actions.push({ label: t('billing.markPaid', 'Mark as paid'), icon: CheckCircle2, onClick: () => run(() => platformCommercialApi.markInvoicePaid(org.id, row.id), t('billing.paid', 'Invoice marked as paid.')) });
    if (row.status === 'DRAFT' || row.status === 'ISSUED') actions.push({ label: t('billing.void', 'Void'), icon: XCircle, tone: 'danger', onClick: () => setVoiding(row) });
    return actions;
  };

  async function run(action, message) {
    try {
      await action();
      done(message);
    } catch (error) {
      toast.error(t('billing.failed', 'We could not save that change.'), error.message);
    }
  }

  const columns = [
    { key: 'period', header: t('billing.period', 'Period'), render: (row) => `${formatDate(row.periodStart)} – ${formatDate(row.periodEnd)}` },
    {
      key: 'amount',
      header: t('billing.amount', 'Amount'),
      render: (row) => (
        <div>
          <p className="font-medium text-slate-900">{money(row.amount, row.currency)}</p>
          {Number(row.discountAmount) > 0 && (
            <p className="text-xs text-slate-500">
              {t('billing.discountLine', 'List {list}, discount {discount}', { list: money(row.listAmount, row.currency), discount: money(row.discountAmount, row.currency) })}
            </p>
          )}
        </div>
      ),
    },
    { key: 'status', header: t('common.status', 'Status'), render: (row) => <Badge tone={INVOICE_TONE[row.status] ?? 'neutral'} dot>{{ DRAFT: t('invoice.draft', 'Draft'), ISSUED: t('invoice.issued', 'Issued'), PAID: t('invoice.paid', 'Paid'), VOID: t('invoice.void', 'Void') }[row.status] ?? row.status}</Badge> },
    { key: 'notes', header: t('billing.notes', 'Notes'), render: (row) => row.voidReason ? t('billing.voidedBecause', 'Voided: {reason}', { reason: row.voidReason }) : (row.notes ?? '—') },
  ];

  return (
    <div className="space-y-6">
      <div className="grid gap-6 lg:grid-cols-2">
        <Card>
          <CardHeader
            title={t('billing.plan', 'Plan')}
            action={sub && <SubscriptionBadge status={sub.status} />}
          />
          {sub ? (
            <>
              <dl className="space-y-2.5 text-sm">
                <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('billing.band', 'Band')}</dt><dd className="font-medium text-slate-900">{sub.bandCode}</dd></div>
                <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('school.studentsEnrolled', 'Enrolled students')}</dt><dd><UsedOfAllowed used={usage.studentsUsed} allowed={usage.studentsAllowed} /></dd></div>
                <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('school.teachers', 'Teachers')}</dt><dd><UsedOfAllowed used={usage.teachersUsed} allowed={usage.teachersAllowed} /></dd></div>
                <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('billing.price', 'List price')}</dt><dd className="font-medium text-slate-900">{money(sub.monthlyPrice, sub.currency)} {t('billing.perMonth', '/ month')} · {money(sub.annualPrice, sub.currency)} {t('billing.perYear', '/ year')}</dd></div>
                <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('school.billingInterval', 'Billing')}</dt><dd className="font-medium text-slate-900">{sub.billingInterval === 'ANNUAL' ? t('billing.annual', 'Annual') : t('billing.monthly', 'Monthly')}</dd></div>
                {sub.introPrice != null && (
                  <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('billing.introPrice', 'Introductory price')}</dt><dd className="font-medium text-slate-900">{money(sub.introPrice, sub.currency)} {t('billing.until', 'until')} {formatDate(sub.introPriceUntil)}</dd></div>
                )}
                {sub.status === 'TRIALING' && <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('school.trialEnds', 'Trial ends')}</dt><dd className="font-medium text-slate-900">{sub.trialEndsAt ? formatDate(sub.trialEndsAt) : '—'}</dd></div>}
                <div className="flex justify-between gap-4"><dt className="text-slate-500">{t('school.periodEnd', 'Current period ends')}</dt><dd className="font-medium text-slate-900">{sub.periodEnd ? formatDate(sub.periodEnd) : '—'}</dd></div>
              </dl>
              <div className="mt-5 flex flex-wrap gap-2">
                <Button size="sm" variant="outline" icon={BadgeDollarSign} onClick={() => { setBandCode(sub.bandCode); setDialog('band'); }}>{t('school.changePlan', 'Change plan')}</Button>
                <Button size="sm" variant="outline" icon={CalendarSync} onClick={() => { setCadence(sub.billingInterval); setDialog('interval'); }}>{t('billing.changeCadence', 'Billing cadence')}</Button>
                <Button size="sm" variant="outline" onClick={() => setDialog('intro')}>{t('billing.setIntro', 'Introductory price')}</Button>
              </div>
            </>
          ) : (
            <p className="text-sm text-slate-500">{t('school.noSubscription', 'This school has no subscription yet.')}</p>
          )}
        </Card>

        <Card>
          <CardHeader title={t('billing.decisions', 'Subscription decisions')} description={t('billing.decisionsHint', 'These change what the school can do. Each needs a reason and is recorded in the audit log.')} />
          {sub ? (
            <div className="space-y-3">
              <div className="flex flex-wrap gap-2">
                {sub.status !== 'SUSPENDED' && sub.status !== 'CANCELLED' && (
                  <Button size="sm" variant="outline" icon={Ban} onClick={() => setDialog('suspend')}>{t('billing.suspend', 'Suspend subscription')}</Button>
                )}
                {(sub.status === 'SUSPENDED' || sub.status === 'PAST_DUE') && (
                  <Button size="sm" variant="outline" icon={RotateCcw} onClick={() => setDialog('restore')}>{t('billing.restore', 'Restore access')}</Button>
                )}
                {sub.status !== 'CANCELLED' && (
                  <Button size="sm" variant="ghost" icon={XCircle} onClick={() => setDialog('cancel')}>{t('billing.cancel', 'Cancel subscription')}</Button>
                )}
              </div>
              <p className="text-xs text-slate-500">{t('billing.decisionsNote', 'Suspending stops sign-in for the whole school; restoring brings it back at once. Cancelling ends the subscription.')}</p>
            </div>
          ) : null}
        </Card>
      </div>

      <Card padded={false}>
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 p-5">
          <div>
            <h2 className="text-base font-semibold text-slate-900">{t('billing.invoices', 'Invoices')}</h2>
            <p className="text-sm text-slate-500">{t('billing.invoicesHint', 'What this school owes Aulara. Family fees inside the school are a different ledger.')}</p>
          </div>
          <Button size="sm" icon={FilePlus2} onClick={() => { setInvoice({ periodStart: sub?.periodStart ?? isoToday(), periodEnd: sub?.periodEnd ?? plusYear(isoToday()), notes: '', discountKind: 'none', discountValue: '', discountReason: '' }); setDialog('invoice'); }}>
            {t('billing.draftInvoice', 'Draft invoice')}
          </Button>
        </div>
        <AsyncView state={invoices} rows={3}>
          {(rows) => <DataTable columns={columns} data={rows} searchable={false} pageSize={6} rowActions={invoiceActions} emptyTitle={t('billing.noInvoices', 'No invoices yet')} className="rounded-none border-0 shadow-none" />}
        </AsyncView>
      </Card>

      <ActionModal
        open={dialog === 'band'}
        onClose={close}
        title={t('school.changePlan', 'Change plan')}
        description={t('billing.bandHint', 'The new limits apply to the school at once.')}
        submitLabel={t('common.save', 'Save')}
        onSubmit={async () => { await platformCommercialApi.assignBand(org.id, bandCode); done(t('billing.bandChanged', 'Plan changed.')); }}
      >
        <AsyncView state={plans} rows={1} rowClassName="h-11 w-full">
          {() => (
            <Select
              label={t('billing.band', 'Band')}
              value={bandCode}
              onChange={(event) => setBandCode(event.target.value)}
              options={bands.map((band) => ({ value: band.code, label: `${band.code} — ${band.maxActiveStudents} ${t('school.students', 'Students').toLowerCase()} · ${band.maxActiveTeachers ?? '—'} ${t('school.teachers', 'Teachers').toLowerCase()}` }))}
            />
          )}
        </AsyncView>
      </ActionModal>

      <ActionModal
        open={dialog === 'interval'}
        onClose={close}
        title={t('billing.changeCadence', 'Billing cadence')}
        submitLabel={t('common.save', 'Save')}
        onSubmit={async () => { await platformCommercialApi.setInterval(org.id, cadence); done(t('billing.cadenceChanged', 'Billing cadence changed.')); }}
      >
        <Select
          label={t('school.billingInterval', 'Billing')}
          value={cadence}
          onChange={(event) => setCadence(event.target.value)}
          options={[{ value: 'ANNUAL', label: t('billing.annual', 'Annual') }, { value: 'MONTHLY', label: t('billing.monthly', 'Monthly') }]}
        />
      </ActionModal>

      <ActionModal
        open={dialog === 'intro'}
        onClose={close}
        title={t('billing.setIntro', 'Introductory price')}
        description={t('billing.introHint', 'Replaces the list price on new invoices until the date, then the list price applies again.')}
        submitLabel={t('common.save', 'Save')}
        onSubmit={async () => { await platformCommercialApi.setIntroPrice(org.id, { price: Number(intro.price), until: intro.until, reason: intro.reason }); done(t('billing.introSet', 'Introductory price set.')); }}
      >
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('billing.introAmount', 'Price')} type="number" min="0" step="0.01" dir="ltr" required value={intro.price} onChange={(event) => setIntro({ ...intro, price: event.target.value })} />
          <Input label={t('billing.introUntil', 'Until')} type="date" dir="ltr" required value={intro.until} onChange={(event) => setIntro({ ...intro, until: event.target.value })} />
          <Textarea label={t('reason.label', 'Reason')} required rows={2} wrapperClassName="sm:col-span-2" value={intro.reason} onChange={(event) => setIntro({ ...intro, reason: event.target.value })} />
        </div>
      </ActionModal>

      <ActionModal
        open={dialog === 'invoice'}
        onClose={close}
        size="lg"
        title={t('billing.draftInvoice', 'Draft invoice')}
        description={t('billing.invoiceHint', 'Drafted at the current price. Issue it when it is ready to send.')}
        submitLabel={t('billing.draft', 'Draft')}
        onSubmit={submitInvoice}
      >
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('billing.periodStart', 'Period start')} type="date" dir="ltr" required value={invoice.periodStart} onChange={(event) => setInvoice({ ...invoice, periodStart: event.target.value })} />
          <Input label={t('billing.periodEnd', 'Period end')} type="date" dir="ltr" required value={invoice.periodEnd} onChange={(event) => setInvoice({ ...invoice, periodEnd: event.target.value })} />
          <Select
            label={t('billing.discount', 'Discount')}
            value={invoice.discountKind}
            onChange={(event) => setInvoice({ ...invoice, discountKind: event.target.value })}
            options={[{ value: 'none', label: t('billing.noDiscount', 'No discount') }, { value: 'percent', label: t('billing.percent', 'Percentage') }, { value: 'fixed', label: t('billing.fixed', 'Fixed amount') }]}
          />
          {invoice.discountKind !== 'none' && (
            <Input label={invoice.discountKind === 'percent' ? t('billing.percentValue', 'Percent (0–100)') : t('billing.fixedValue', 'Amount')} type="number" min="0" step="0.01" dir="ltr" required value={invoice.discountValue} onChange={(event) => setInvoice({ ...invoice, discountValue: event.target.value })} />
          )}
          {invoice.discountKind !== 'none' && (
            <Textarea label={t('billing.discountReason', 'Reason for the discount')} required rows={2} wrapperClassName="sm:col-span-2" value={invoice.discountReason} onChange={(event) => setInvoice({ ...invoice, discountReason: event.target.value })} />
          )}
          <Textarea label={t('billing.notes', 'Notes')} rows={2} wrapperClassName="sm:col-span-2" value={invoice.notes} onChange={(event) => setInvoice({ ...invoice, notes: event.target.value })} />
        </div>
      </ActionModal>

      <ReasonDialog open={dialog === 'suspend'} onClose={close} title={t('billing.suspend', 'Suspend subscription')} message={t('billing.suspendMessage', 'The school and all its users are locked out until access is restored.')} confirmLabel={t('billing.suspend', 'Suspend subscription')} onSubmit={async (reason) => { await platformCommercialApi.suspend(org.id, reason); done(t('billing.suspended', 'Subscription suspended.')); }} />
      <ReasonDialog open={dialog === 'restore'} onClose={close} required={false} tone="primary" title={t('billing.restore', 'Restore access')} message={t('billing.restoreMessage', 'The school can sign in again straight away.')} confirmLabel={t('billing.restore', 'Restore access')} onSubmit={async (reason) => { await platformCommercialApi.restore(org.id, reason || undefined); done(t('billing.restored', 'Access restored.')); }} />
      <ReasonDialog open={dialog === 'cancel'} onClose={close} title={t('billing.cancel', 'Cancel subscription')} message={t('billing.cancelMessage', 'The subscription ends. The school’s data is never deleted by this.')} confirmLabel={t('billing.cancel', 'Cancel subscription')} onSubmit={async (reason) => { await platformCommercialApi.cancel(org.id, reason); done(t('billing.cancelled', 'Subscription cancelled.')); }} />
      <ReasonDialog open={Boolean(voiding)} onClose={() => setVoiding(null)} title={t('billing.voidInvoice', 'Void this invoice?')} message={t('billing.voidMessage', 'A voided invoice stays on record but is no longer owed.')} confirmLabel={t('billing.void', 'Void')} onSubmit={async (reason) => { await platformCommercialApi.voidInvoice(org.id, voiding.id, reason); done(t('billing.voided', 'Invoice voided.')); }} />
    </div>
  );
}
