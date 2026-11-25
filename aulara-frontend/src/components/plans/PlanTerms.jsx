import { Input, Select } from '@/components/ui/Input';
import { useI18n } from '@/hooks/useI18n';
import { addDays, todayISO } from '@/utils/dates';

/**
 * The terms of a plan — kind, sessions, dates, price — shared by "New plan" and by approving a family's first-plan request,
 * so the two can never disagree about what a plan needs. The server's rules are mirrored here: a pack needs at least one
 * session, the price is not negative, and the plan must end AFTER it starts (a same-day plan is refused by the server).
 */
export const initialTerms = () => ({ type: 'PACK', totalSessions: '10', startDate: todayISO(), endDate: addDays(todayISO(), 30), price: '' });

export function validateTerms(v, t) {
  const required = t('form.required', 'This field is required');
  return {
    totalSessions: v.type === 'PACK' && !(Number(v.totalSessions) >= 1) ? t('plan.sessionsRequired', 'Enter at least 1 session.') : '',
    startDate: v.startDate ? '' : required,
    endDate: !v.endDate ? required : v.startDate && v.endDate <= v.startDate ? t('plan.endAfterStart', 'Must end after it starts.') : '',
    price: v.price !== '' && Number(v.price) >= 0 ? '' : required,
  };
}

/** The request body for the terms (a monthly plan carries no session count). */
export const termsBody = (v) => ({
  type: v.type,
  totalSessions: v.type === 'PACK' ? Number(v.totalSessions) : undefined,
  startDate: v.startDate,
  endDate: v.endDate,
  price: Number(v.price),
});

export function PlanTermsFields({ form }) {
  const { t } = useI18n();
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2">
        <Select
          label={t('plan.type', 'Kind of plan')}
          required
          {...form.bind('type')}
          options={[
            { value: 'PACK', label: t('plan.typePack', 'Session pack') },
            { value: 'MONTHLY', label: t('plan.typeMonthly', 'Monthly') },
          ]}
        />
        {form.values.type === 'PACK' && (
          <Input label={t('plan.totalSessions', 'Sessions in the pack')} type="number" min="1" step="1" required {...form.bind('totalSessions')} error={form.errors.totalSessions} />
        )}
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <Input label={t('plan.startDate', 'Starts')} type="date" required {...form.bind('startDate')} error={form.errors.startDate} />
        <Input label={t('plan.endDate', 'Ends')} type="date" required {...form.bind('endDate')} error={form.errors.endDate} />
      </div>
      <Input label={t('plan.price', 'Price')} type="number" min="0" step="0.01" required {...form.bind('price')} error={form.errors.price} />
    </>
  );
}
