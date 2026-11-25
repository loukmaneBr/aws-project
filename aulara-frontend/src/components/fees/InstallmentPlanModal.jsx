import { useState } from 'react';
import { chargeTypeLabels } from '@/components/fees/labels';
import { Button } from '@/components/ui/Button';
import { Input, Select } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { addDays, todayISO } from '@/utils/dates';
import { chargeApi } from '@/api/chargeApi';

/** The split the server will make: equal parts to the cent, the last one taking any remainder (200 in 3 → 66.66, 66.66, 66.68). */
export function splitInstallments(total, count) {
  const cents = Math.round(Number(total) * 100);
  const each = Math.floor(cents / count);
  const parts = Array.from({ length: count }, () => each);
  parts[count - 1] += cents - each * count;
  return parts.map((part) => part / 100);
}

/**
 * Spreads what a student owes over several due dates (a monthly or weekly cadence from the first date). Each installment is
 * its own charge, so each can be paid, partly paid or voided on its own.
 */
export function InstallmentPlanModal({ open, studentId, currency, onClose, onCreated }) {
  const { t, formatCurrency } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const required = t('form.required', 'This field is required');
  const form = useForm({ type: 'TUITION', totalAmount: '', installmentCount: '3', firstDueDate: addDays(todayISO(), 7), cadence: 'MONTHLY' }, (v) => ({
    totalAmount: Number(v.totalAmount) > 0 ? '' : required,
    installmentCount: Number(v.installmentCount) >= 2 ? '' : t('fees.installmentsMin', 'Use at least 2 installments.'),
    firstDueDate: v.firstDueDate ? '' : required,
  }));
  const count = Number(form.values.installmentCount);
  const preview = Number(form.values.totalAmount) > 0 && count >= 2 && count <= 60 ? splitInstallments(form.values.totalAmount, count) : null;
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      const created = await chargeApi.createPlan({
        studentId,
        type: v.type,
        totalAmount: Number(v.totalAmount),
        installmentCount: Number(v.installmentCount),
        firstDueDate: v.firstDueDate,
        cadence: v.cadence,
      });
      onCreated(created);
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
      title={t('fees.installmentTitle', 'Installment plan')}
      description={t('fees.installmentHint', 'Splits one amount into several charges, each with its own due date.')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="installment-form" loading={busy}>
            {t('fees.installmentCreate', 'Create installments')}
          </Button>
        </>
      }
    >
      <form id="installment-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Select label={t('fees.chargeType', 'Type')} required {...form.bind('type')} options={Object.entries(chargeTypeLabels(t)).map(([value, label]) => ({ value, label }))} />
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('fees.totalAmount', 'Total amount')} type="number" step="0.01" min="0.01" required {...form.bind('totalAmount')} error={form.errors.totalAmount} />
          <Input label={t('fees.installmentCount', 'Number of installments')} type="number" step="1" min="2" max="60" required {...form.bind('installmentCount')} error={form.errors.installmentCount} />
        </div>
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('fees.firstDue', 'First due date')} type="date" required {...form.bind('firstDueDate')} error={form.errors.firstDueDate} />
          <Select
            label={t('fees.cadence', 'Repeats')}
            {...form.bind('cadence')}
            options={[
              { value: 'MONTHLY', label: t('fees.cadenceMonthly', 'Every month') },
              { value: 'WEEKLY', label: t('fees.cadenceWeekly', 'Every week') },
            ]}
          />
        </div>
        {preview && (
          <p className="rounded-lg bg-slate-50 px-4 py-3 text-sm text-slate-600 dark:bg-slate-800/50">
            {t('fees.installmentPreview', '{count} charges: {parts}', { count: preview.length, parts: preview.map((part) => formatCurrency(part, currency)).join(' · ') })}
          </p>
        )}
      </form>
    </Modal>
  );
}
