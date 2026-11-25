import { useState } from 'react';
import { CircleCheck, Pencil, Plus, Star, Trash2 } from 'lucide-react';
import { platformPlanApi } from '@/api/platformPlanApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { DataTable } from '@/components/ui/DataTable';
import { Input } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

const EMPTY = { code: '', maxActiveStudents: '', maxActiveTeachers: '', monthlyPrice: '', annualPrice: '', currency: 'DZD', sortOrder: '' };

/**
 * Super Admin: the subscription catalogue (PA-12, PA-13). A band is a size: how many students and teachers a school may
 * have, and what it costs monthly or yearly. Edits apply in place — a raised or lowered limit reaches every school on the
 * band at once, and already-drafted invoices keep the price they were drafted at.
 */
export default function PlansPage() {
  const { t, formatCurrency, formatNumber } = useI18n();
  const toast = useToast();
  const plans = useAsync((signal) => platformPlanApi.catalog({ signal }), []);
  const [dialog, setDialog] = useState(null); // { mode: 'create'|'edit', plan, band? }
  const [form, setForm] = useState(EMPTY);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [retiring, setRetiring] = useState(null);
  const [showRetired, setShowRetired] = useState(false);

  const open = (mode, plan, band) => {
    setError('');
    setForm(
      band
        ? {
            code: band.code,
            maxActiveStudents: band.maxActiveStudents,
            maxActiveTeachers: band.maxActiveTeachers ?? '',
            monthlyPrice: band.monthlyPrice,
            annualPrice: band.annualPrice,
            currency: band.currency,
            sortOrder: band.sortOrder ?? '',
          }
        : EMPTY,
    );
    setDialog({ mode, plan, band });
  };
  const close = () => !busy && setDialog(null);
  const set = (field) => (event) => setForm((current) => ({ ...current, [field]: event.target.value }));

  const submit = async (event) => {
    event?.preventDefault();
    const numbers = { maxActiveStudents: Number(form.maxActiveStudents), monthlyPrice: Number(form.monthlyPrice), annualPrice: Number(form.annualPrice) };
    if (dialog.mode === 'create' && !form.code.trim()) return setError(t('plans.codeRequired', 'Give the band a code, such as SMALL.'));
    if (!(numbers.maxActiveStudents > 0)) return setError(t('plans.studentsRequired', 'The student limit must be at least 1.'));
    if (form.maxActiveTeachers !== '' && !(Number(form.maxActiveTeachers) > 0)) return setError(t('plans.teachersInvalid', 'The teacher limit must be at least 1.'));
    if (form.monthlyPrice === '' || form.annualPrice === '' || numbers.monthlyPrice < 0 || numbers.annualPrice < 0) return setError(t('plans.pricesRequired', 'Enter both prices (0 or more).'));
    setBusy(true);
    setError('');
    try {
      const body = {
        ...numbers,
        maxActiveTeachers: form.maxActiveTeachers === '' ? undefined : Number(form.maxActiveTeachers),
        currency: form.currency.trim().toUpperCase(),
        sortOrder: form.sortOrder === '' ? undefined : Number(form.sortOrder),
      };
      if (dialog.mode === 'create') await platformPlanApi.createBand(dialog.plan.id, { ...body, code: form.code.trim().toUpperCase() });
      else await platformPlanApi.editBand(dialog.band.id, body);
      toast.success(dialog.mode === 'create' ? t('plans.created', 'Band created.') : t('plans.saved', 'Band saved. Schools on it have the new limits.'));
      setDialog(null);
      plans.reload();
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy(false);
    }
  };

  const act = async (action, message) => {
    try {
      await action();
      toast.success(message);
      plans.reload();
    } catch (failure) {
      toast.error(t('plans.failed', 'That change was refused.'), failure.message);
    }
  };

  const columns = (plan) => [
    { key: 'code', header: t('plans.code', 'Band'), sortable: true, render: (row) => <span className="font-semibold text-slate-900">{row.code}</span> },
    { key: 'maxActiveStudents', header: t('school.students', 'Students'), sortable: true, render: (row) => formatNumber(row.maxActiveStudents) },
    { key: 'maxActiveTeachers', header: t('school.teachers', 'Teachers'), sortable: true, render: (row) => (row.maxActiveTeachers == null ? '—' : formatNumber(row.maxActiveTeachers)) },
    { key: 'monthlyPrice', header: t('plans.monthly', 'Monthly'), sortable: true, render: (row) => formatCurrency(Number(row.monthlyPrice), row.currency) },
    { key: 'annualPrice', header: t('plans.annual', 'Annual'), sortable: true, render: (row) => formatCurrency(Number(row.annualPrice), row.currency) },
    {
      key: 'state',
      header: t('common.status', 'Status'),
      noSearch: true,
      render: (row) => (
        <span className="inline-flex flex-wrap gap-1.5">
          {row.isDefault && <Badge tone="primary" icon={Star}>{t('plans.default', 'Default')}</Badge>}
          <Badge tone={row.active ? 'success' : 'neutral'} dot>{row.active ? t('status.active', 'Active') : t('plans.retired', 'Retired')}</Badge>
        </span>
      ),
    },
  ];

  const rowActions = (plan) => (row) => [
    { label: t('common.edit', 'Edit'), icon: Pencil, onClick: () => open('edit', plan, row) },
    row.active && !row.isDefault ? { label: t('plans.makeDefault', 'Make the default for new schools'), icon: CircleCheck, onClick: () => act(() => platformPlanApi.setDefault(row.id), t('plans.defaultSet', '{code} is now the default band.', { code: row.code })) } : null,
    row.active && !row.isDefault ? { label: t('plans.retire', 'Retire'), icon: Trash2, tone: 'danger', onClick: () => setRetiring(row) } : null,
  ];

  return (
    <>
      <PageHeader
        title={t('plans.title', 'Subscription plans')}
        description={t('plans.pageHint', 'The catalogue schools subscribe to: bands by student and teacher limits, with their prices.')}
      />
      <AsyncView state={plans} rows={3} rowClassName="h-40 w-full">
        {(list) =>
          list.length === 0 ? (
            <p className="text-sm text-slate-500">{t('plans.none', 'There are no plans yet.')}</p>
          ) : (
            <div className="space-y-6">
              {list.map((plan) => {
                // Retired bands can never be deleted, so they would pile up: hidden unless asked for.
                const retired = plan.bands.filter((band) => !band.active).length;
                return (
                  <Card key={plan.id} padded={false}>
                    <div className="p-5 pb-0 sm:p-6 sm:pb-0">
                      <CardHeader
                        title={plan.name}
                        description={t('plans.planHint', 'Plan {code} · version {version}', { code: plan.code, version: plan.version })}
                        action={
                          <div className="flex flex-wrap items-center justify-end gap-3">
                            {retired > 0 && (
                              <label className="inline-flex cursor-pointer items-center gap-2 text-sm text-slate-600">
                                <input type="checkbox" checked={showRetired} onChange={(event) => setShowRetired(event.target.checked)} className="h-4 w-4 rounded border-slate-300 accent-primary-600" />
                                {t('plans.showRetired', 'Show retired ({count})', { count: formatNumber(retired) })}
                              </label>
                            )}
                            <Button size="sm" icon={Plus} onClick={() => open('create', plan)}>
                              {t('plans.addBand', 'Add band')}
                            </Button>
                          </div>
                        }
                      />
                    </div>
                    <DataTable
                      caption={plan.name}
                      columns={columns(plan)}
                      data={showRetired ? plan.bands : plan.bands.filter((band) => band.active)}
                      searchable={false}
                      pageSize={10}
                      rowActions={rowActions(plan)}
                      emptyTitle={t('plans.noBands', 'No bands yet')}
                      className="rounded-none border-0 shadow-none"
                    />
                  </Card>
                );
              })}
            </div>
          )
        }
      </AsyncView>

      <Modal
        open={Boolean(dialog)}
        onClose={close}
        size="md"
        title={dialog?.mode === 'create' ? t('plans.addBand', 'Add band') : t('plans.editBand', 'Edit band {code}', { code: dialog?.band?.code })}
        description={dialog?.mode === 'edit' ? t('plans.editHint', 'Limits apply to every school on this band at once. Drafted invoices keep their price.') : undefined}
        footer={
          <>
            <Button variant="outline" onClick={close} disabled={busy}>{t('common.cancel', 'Cancel')}</Button>
            <Button onClick={submit} loading={busy}>{t('common.save', 'Save')}</Button>
          </>
        }
      >
        <form onSubmit={submit} noValidate className="grid gap-4 sm:grid-cols-2">
          {error && <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 sm:col-span-2 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">{error}</p>}
          <Input label={t('plans.code', 'Band')} required dir="ltr" disabled={dialog?.mode === 'edit'} value={form.code} onChange={set('code')} hint={t('plans.codeHint', 'A short name such as SMALL or GROWTH. It cannot be changed later.')} wrapperClassName="sm:col-span-2" />
          <Input label={t('plans.studentLimit', 'Student limit')} type="number" min="1" required dir="ltr" value={form.maxActiveStudents} onChange={set('maxActiveStudents')} />
          <Input label={t('plans.teacherLimit', 'Teacher limit')} type="number" min="1" dir="ltr" value={form.maxActiveTeachers} onChange={set('maxActiveTeachers')} hint={dialog?.mode === 'create' ? t('plans.teacherHint', 'Empty = a fifth of the student limit.') : undefined} />
          <Input label={t('plans.monthlyPrice', 'Monthly price')} type="number" min="0" step="0.01" required dir="ltr" value={form.monthlyPrice} onChange={set('monthlyPrice')} />
          <Input label={t('plans.annualPrice', 'Annual price')} type="number" min="0" step="0.01" required dir="ltr" value={form.annualPrice} onChange={set('annualPrice')} />
          <Input label={t('plans.currency', 'Currency')} required maxLength={3} dir="ltr" value={form.currency} onChange={set('currency')} hint={t('plans.currencyHint', 'Three letters, such as DZD.')} />
          <Input label={t('plans.sortOrder', 'Order')} type="number" dir="ltr" value={form.sortOrder} onChange={set('sortOrder')} />
        </form>
      </Modal>

      <ConfirmDialog
        open={Boolean(retiring)}
        onClose={() => setRetiring(null)}
        title={t('plans.retireTitle', 'Retire this band?')}
        message={t('plans.retireMessage', '{code} is hidden from the catalogue. It is refused if a school is still on it.', { code: retiring?.code })}
        confirmLabel={t('plans.retire', 'Retire')}
        onConfirm={() => {
          const band = retiring;
          setRetiring(null);
          act(() => platformPlanApi.retireBand(band.id), t('plans.retiredDone', '{code} is retired.', { code: band.code }));
        }}
      />
    </>
  );
}
