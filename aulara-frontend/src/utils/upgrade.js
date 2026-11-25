/**
 * The sentence for a 422 `upgrade_required` — the plan's active-student or active-teacher limit — read from the backend's own counts
 * (`ApiError.upgradeLimit`). Null for any other error. Every translated string uses a literal key so `npm run i18n` can extract it.
 */
export function upgradeMessage(t, error) {
  if (!error?.isUpgradeRequired) return null;
  const limit = error.upgradeLimit;
  if (!limit) return t('plan.upgradeGeneric', 'Your plan does not allow adding more. Upgrade the plan to continue.');
  return limit.resource === 'teachers'
    ? t('plan.upgradeTeachers', 'Your plan allows {allowed} active teachers and {current} are in use. Upgrade the plan to add another.', limit)
    : t('plan.upgradeStudents', 'Your plan allows {allowed} enrolled students and {current} are in use. Upgrade the plan to enrol another.', limit);
}
