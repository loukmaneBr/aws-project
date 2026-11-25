import { userAuditApi } from '@/api/userAuditApi';
import { courseAuditApi } from '@/api/courseAuditApi';
import { organizationAuditApi } from '@/api/organizationAuditApi';
import { sessionAuditApi } from '@/api/sessionAuditApi';
import { financeApi } from '@/api/financeApi';
import { paymentApi } from '@/api/paymentApi';
import { subscriptionApi } from '@/api/subscriptionApi';
import { sessionStatsApi } from '@/api/sessionStatsApi';
import { changeRequestApi } from '@/api/changeRequestApi';
import { courseApi } from '@/api/courseApi';
import { userAdminApi } from '@/api/userAdminApi';
import { useAsync } from '@/hooks/useAsync';
import { useSessionsBetween } from '@/hooks/useSessionsBetween';
import { addDays, todayISO } from '@/utils/dates';
import { hasCapability, isAdminLevel, isBranchScoped } from '@/utils/permissions';

/** An audit entry → a feed row. `source` says which trail it came from, which is what decides its icon. */
const feedRow = (source, entry) => ({
  id: `${source}-${entry.id}`,
  kind: source === 'academic' ? 'class' : source === 'sessions' ? (entry.entityType === 'Attendance' ? 'attendance' : 'session') : source === 'users' ? 'user' : 'organization',
  text: entry.summary,
  at: entry.at,
});

/**
 * Everything the school-management dashboard (owner, administrator, branch manager, front desk) shows, one independent call per
 * figure so that a failure in one never blanks the others, and so that nobody is asked for anything they may not read.
 *
 * The scope rule: the backend's statistics endpoints (user, subscription and payment stats, change requests, debtors) cover the
 * WHOLE school — only the course list and the session list are confined to a person's branches. So a person limited to
 * branches (`user.branchIds`) is never given a school-wide figure: they see what the confined endpoints answer. A person
 * with the whole school sees the statistics they hold the capability for (owners and administrators hold all).
 */
export function useSchoolDashboard(user) {
  const admin = isAdminLevel(user);
  const scoped = isBranchScoped(user);
  const reports = hasCapability(user, 'RUN_REPORTS') && !scoped; // user / subscription / session statistics
  const viewFinance = hasCapability(user, 'VIEW_FINANCE') && !scoped;
  const decide = hasCapability(user, 'DECIDE_CHANGE_REQUESTS') && !scoped;
  const today = todayISO();

  // The school's courses with their enrolment counts (`GET /api/courses`, open to every signed-in role).
  const courses = useAsync((signal) => courseApi.list({ signal }), []);

  // Today and the next two weeks, as the server scopes them to the caller (and confines them to their branches).
  const sessions = useSessionsBetween(today, addDays(today, 14));

  const userStats = useAsync((signal) => (reports ? userAdminApi.stats({ signal }) : Promise.resolve(null)), [reports]);
  const plans = useAsync((signal) => (reports ? subscriptionApi.stats({ signal }) : Promise.resolve(null)), [reports]);
  const pending = useAsync(
    async (signal) => {
      if (reports) return { count: (await sessionStatsApi.stats({ signal })).pendingChangeRequests };
      if (decide) return { count: (await changeRequestApi.list({ status: 'PENDING', signal })).length };
      return null;
    },
    [reports, decide],
  );

  // Money: the owner's overview for owners and administrators; the month's payments for staff who may view finance.
  const money = useAsync(
    async (signal) => {
      if (admin) return { kind: 'summary', ...(await financeApi.summary({ signal })) };
      if (viewFinance) return { kind: 'payments', ...(await paymentApi.summary({ signal })) };
      return null;
    },
    [admin, viewFinance],
  );

  // Recent activity: the audit trails of the people, structure, schedule and the school itself — owners and administrators only.
  const activity = useAsync(
    async (signal) => {
      if (!admin) return null;
      const [users, academic, schedule, school] = await Promise.all([
        userAuditApi.list({ size: 5 }, { signal }),
        courseAuditApi.list({ size: 5 }, { signal }),
        sessionAuditApi.list({ size: 5 }, { signal }),
        organizationAuditApi.list({ size: 5 }, { signal }),
      ]);
      return [
        ...users.items.map((entry) => feedRow('users', entry)),
        ...academic.items.map((entry) => feedRow('academic', entry)),
        ...schedule.items.map((entry) => feedRow('sessions', entry)),
        ...school.items.map((entry) => feedRow('organization', entry)),
      ]
        .sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime())
        .slice(0, 7);
    },
    [admin],
  );

  return { admin, scoped, reports, viewFinance, decide, courses, sessions, userStats, plans, pending, money, activity };
}
