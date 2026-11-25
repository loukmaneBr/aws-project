import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useTenant } from '@/hooks/useTenant';
import { hasCapability, isAdminLevel } from '@/utils/permissions';
import { receivablesApi } from '@/api/receivablesApi';
import { financeApi } from '@/api/financeApi';
import { chargeApi } from '@/api/chargeApi';

/**
 * The currency the school's money is in. The backend keeps no currency on the school itself — it is carried by each money
 * record — so it is read from the first record the signed-in person is allowed to see:
 *   • an owner or administrator: the finance summary (`GET /api/finance/summary`);
 *   • other staff holding VIEW_FINANCE: a charge (`GET /api/charges`);
 *   • a parent: the picked child's family balance; a student: their own (`GET /api/receivables/students/{id}/family-balance`).
 * Everyone else (a teacher, staff without finance powers) sees no money, so gets none. While it loads, or when the school has no
 * money record to read it from (or when `enabled` is false, because the caller already has the figure), it is `undefined`, and `formatCurrency` then shows the bare number — never a guessed currency.
 */
export function useSchoolCurrency({ enabled = true } = {}) {
  const { user } = useAuth();
  const { activeChild } = useTenant();
  const studentId = user.apiRole === 'PARENT' ? activeChild?.studentId : user.apiRole === 'STUDENT' ? user.apiUserId : null;
  const source = !enabled ? null : isAdminLevel(user) ? 'summary' : hasCapability(user, 'VIEW_FINANCE') ? 'charges' : studentId ? 'balance' : null;

  const { data } = useAsync(
    async (signal) => {
      if (source === 'summary') return (await financeApi.summary({ signal })).currency;
      if (source === 'charges') return (await chargeApi.list({ size: 1, signal })).content?.[0]?.currency;
      if (source === 'balance') return (await receivablesApi.familyBalance(studentId, { signal })).currency;
      return undefined;
    },
    [source, studentId],
  );
  return data ?? undefined;
}
