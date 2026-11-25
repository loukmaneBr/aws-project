/** One wording for charges and payments on every money screen. */
export const CHARGE_STATUS_TONE = { OPEN: 'info', PARTIAL: 'warning', PAID: 'success', OVERDUE: 'danger', VOID: 'neutral' };

export const chargeStatusLabels = (t) => ({
  OPEN: t('fees.open', 'Open'),
  PARTIAL: t('fees.partial', 'Partially paid'),
  PAID: t('fees.paid', 'Paid'),
  OVERDUE: t('fees.overdue', 'Overdue'),
  VOID: t('fees.void', 'Voided'),
});

export const chargeTypeLabels = (t) => ({
  REGISTRATION: t('fees.registration', 'Registration'),
  TUITION: t('fees.tuition', 'Tuition'),
  PACK: t('fees.pack', 'Pack'),
  OTHER: t('fees.other', 'Other'),
});

export const paymentMethodLabels = (t) => ({
  CASH: t('fees.cash', 'Cash'),
  CARD: t('fees.card', 'Card'),
  TRANSFER: t('fees.transfer', 'Bank transfer'),
});

/** `2026-10` for a date (the month a payment or summary belongs to). */
export const monthOf = (iso) => iso.slice(0, 7);

/** First and last day of a `yyyy-MM` month, as `YYYY-MM-DD`. */
export function monthRange(month) {
  const [year, number] = month.split('-').map(Number);
  const last = new Date(year, number, 0).getDate();
  return { from: `${month}-01`, to: `${month}-${String(last).padStart(2, '0')}` };
}
