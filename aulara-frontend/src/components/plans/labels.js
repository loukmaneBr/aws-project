/** One wording for a plan's kind and state on every screen (`PACK | MONTHLY`, `ACTIVE | EXPIRING_SOON | EXPIRED`). */
export const PLAN_STATUS_TONE = { ACTIVE: 'success', EXPIRING_SOON: 'warning', EXPIRED: 'neutral' };

export const planTypeLabel = (t, type) => (type === 'PACK' ? t('plan.typePack', 'Session pack') : t('plan.typeMonthly', 'Monthly'));

export const planStatusLabel = (t, status) =>
  ({ ACTIVE: t('plan.statusActive', 'Active'), EXPIRING_SOON: t('plan.statusExpiring', 'Ends soon'), EXPIRED: t('plan.statusExpired', 'Expired') })[status] ?? status;

/** How many sessions a plan has left, for display: `7 / 10` for a pack, a dash for a monthly plan. */
export const sessionsLeftLabel = (plan) => (plan.type === 'PACK' ? `${plan.sessionsLeft} / ${plan.totalSessions}` : '—');
