import { Badge } from '@/components/ui/Badge';
import { CHARGE_STATUS_TONE, chargeStatusLabels, chargeTypeLabels } from '@/components/fees/labels';
import { useI18n } from '@/hooks/useI18n';

/**
 * One charge, with everything the server says about it: what is owed (gross, discount, payable), what has been paid and what
 * is left, which installment it is, and why it was voided. `student` (a name or "#id") is shown on school-wide lists; `actions`
 * is the row's buttons. The money is `payable` (amount − discount); `covered` is what payments have been put on it.
 */
export function ChargeRow({ charge, currency, student, actions }) {
  const { t, formatCurrency, formatDate } = useI18n();
  const money = (value) => formatCurrency(value, charge.currency ?? currency);
  const discounted = Number(charge.discountAmount) > 0;
  const partlyPaid = charge.status === 'PARTIAL' || (charge.status === 'OVERDUE' && Number(charge.covered) > 0);

  return (
    <li className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
      <div className="min-w-0">
        <p className="font-medium text-slate-900">
          {student && <span className="me-2 text-slate-500">{student} ·</span>}
          {chargeTypeLabels(t)[charge.type] ?? charge.type}
          {charge.installmentNumber ? <span className="ms-2 text-xs font-normal text-slate-500">{t('fees.installmentNumber', 'Installment {n}', { n: charge.installmentNumber })}</span> : null}
        </p>
        <p className="text-xs text-slate-500">{t('fees.dueOn', 'Due {date}', { date: formatDate(charge.dueDate) })}</p>
        {discounted && (
          <p className="text-xs text-slate-500">
            {t('fees.discountLine', 'Discount {amount}', { amount: money(charge.discountAmount) })}
            {charge.discountReason ? ` · ${charge.discountReason}` : ''}
          </p>
        )}
        {charge.status === 'VOID' && charge.voidReason && <p className="text-xs text-slate-500">{t('fees.voidedBecause', 'Voided: {reason}', { reason: charge.voidReason })}</p>}
        {partlyPaid || (charge.status === 'OPEN' && Number(charge.covered) > 0) ? (
          <p className="text-xs text-warning-700 dark:text-warning-300">
            {t('fees.paidLeft', 'Paid {paid} · {left} left', { paid: money(charge.covered), left: money(charge.outstanding) })}
          </p>
        ) : null}
      </div>
      <div className="flex flex-wrap items-center justify-end gap-3">
        <span className="text-end">
          {discounted && <span className="block text-xs text-slate-400 line-through">{money(charge.amount)}</span>}
          <span className="font-semibold text-slate-900">{money(charge.payable)}</span>
        </span>
        <Badge tone={CHARGE_STATUS_TONE[charge.status] ?? 'neutral'} dot>
          {chargeStatusLabels(t)[charge.status] ?? charge.status}
        </Badge>
        {actions}
      </div>
    </li>
  );
}
