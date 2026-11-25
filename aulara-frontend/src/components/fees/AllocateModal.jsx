import { useState } from 'react';
import { paymentMethodLabels } from '@/components/fees/labels';
import { Button } from '@/components/ui/Button';
import { Input, Select } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { useAsync } from '@/hooks/useAsync';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { chargeApi } from '@/api/chargeApi';
import { paymentApi } from '@/api/paymentApi';

/**
 * Owner/administrator only: puts part of one of the student's payments on this charge by hand. Normally a payment is applied
 * to the oldest charges by itself, so this is the correction tool — it rewrites how settled money is split, which is why it
 * is never delegable and is recorded in the finance history. The server checks the payment is the same student's, that the
 * charge is not void, and that the amount fits both what the payment has left and what the charge still needs, and says which
 * of those failed. The dialog opens on the charge as the server holds it now (`GET /api/charges/{id}`) and shows the payment picked (`GET /api/payments/{id}`) so the
 * amount that will be moved is clear before it is.
 */
export function AllocateModal({ open, charge, currency, onClose, onAllocated }) {
  const { t, formatCurrency, formatDate } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const fresh = useAsync((signal) => (open && charge ? chargeApi.get(charge.id, { signal }) : Promise.resolve(null)), [open, charge?.id]);
  const current = fresh.data ?? charge;
  const payments = useAsync((signal) => (open && charge ? paymentApi.list({ studentId: charge.studentId, size: 100, signal }) : Promise.resolve(null)), [open, charge?.id]);
  const options = (payments.data?.content ?? []).map((payment) => ({
    value: String(payment.id),
    label: `${formatDate(payment.paidAt)} · ${formatCurrency(payment.amount, currency)} · ${paymentMethodLabels(t)[payment.method] ?? payment.method}`,
  }));
  const required = t('form.required', 'This field is required');
  const form = useForm({ paymentId: '', amount: charge ? String(charge.outstanding ?? '') : '' }, (v) => ({
    paymentId: v.paymentId ? '' : required,
    amount: Number(v.amount) > 0 ? '' : required,
  }));
  const chosen = useAsync((signal) => (open && form.values.paymentId ? paymentApi.get(Number(form.values.paymentId), { signal }) : Promise.resolve(null)), [open, form.values.paymentId]);
  const closed = current && (current.status === 'VOID' || current.status === 'PAID');
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await chargeApi.allocate(charge.id, { paymentId: Number(v.paymentId), amount: Number(v.amount) });
      onAllocated();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });

  return (
    <Modal
      open={open}
      onClose={close}
      title={t('fees.allocateTitle', 'Apply a payment to this charge')}
      description={t('fees.allocateHint', 'This changes how settled money is split between charges. It is recorded in the finance history.')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="allocate-form" loading={busy} disabled={Boolean(closed)}>
            {t('fees.allocate', 'Apply a payment')}
          </Button>
        </>
      }
    >
      <form id="allocate-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        {payments.data && options.length === 0 ? (
          <p className="text-sm text-slate-600">{t('fees.noPaymentsToAllocate', 'This student has no payment to put on a charge.')}</p>
        ) : (
          <Select label={t('fees.payment', 'Payment')} required {...form.bind('paymentId')} error={form.errors.paymentId} placeholder={t('common.select', 'Select…')} options={options} />
        )}
        {chosen.data && (
          <p className="text-xs text-slate-500">
            {t('fees.paymentPicked', 'Payment #{id}: {amount}, paid {date}.', { id: chosen.data.id, amount: formatCurrency(chosen.data.amount, currency), date: formatDate(chosen.data.paidAt) })}
            {current && chosen.data.studentId !== current.studentId && <span className="ms-1 font-medium text-danger-700 dark:text-danger-300">{t('fees.paymentOtherStudent', 'It belongs to another student.')}</span>}
          </p>
        )}
        {closed && <p className="text-sm text-warning-700 dark:text-warning-300">{t('fees.chargeClosed', 'This charge can no longer receive money.')}</p>}
        <Input label={t('fees.amount', 'Amount')} type="number" step="0.01" min="0.01" required {...form.bind('amount')} error={form.errors.amount} hint={current ? t('fees.allocateLeft', 'This charge still needs {amount}.', { amount: formatCurrency(current.outstanding, current.currency ?? currency) }) : undefined} />
      </form>
    </Modal>
  );
}
