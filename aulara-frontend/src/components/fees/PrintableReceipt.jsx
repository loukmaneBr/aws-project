import { courseApi } from '@/api/courseApi';
import { enrollmentApi } from '@/api/enrollmentApi';
import { groupApi } from '@/api/groupApi';
import { paymentApi } from '@/api/paymentApi';
import { receivablesApi } from '@/api/receivablesApi';
import { subscriptionApi } from '@/api/subscriptionApi';
import { userAdminApi } from '@/api/userAdminApi';
import { chargeTypeLabels, paymentMethodLabels } from '@/components/fees/labels';
import { planTypeLabel, sessionsLeftLabel } from '@/components/plans/labels';
import { SchoolLogo } from '@/components/ui/SchoolLogo';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';
import { useTenant } from '@/hooks/useTenant';

/** The group of a course the student sits in: the roster of each active group of the course is read until the student is found (null when none can be read or none holds them). */
async function groupOfStudent(courseId, studentId, signal) {
  const groups = (await groupApi.listByCourse(courseId, { signal })).filter((group) => group.status === 'ACTIVE').slice(0, 25);
  for (const group of groups) {
    const roster = await enrollmentApi.roster(group.id, { signal }).catch(() => []);
    if (roster.some((entry) => entry.studentId === studentId)) return group;
  }
  return null;
}

/**
 * What the paper receipt adds to the receipt itself, each piece read from its own existing route and each optional: a person who may not read one of them
 * (a front-desk clerk cannot read a balance, a role that cannot list rosters cannot name the group) simply gets a receipt without that line.
 *   the student's phone and guardians  GET /api/users/{id}/detail
 *   the plan the payment was booked on  GET /api/payments/{id}, GET /api/subscriptions/{id} (or the student's current plan), GET /api/courses/{id}
 *   the group                           GET /api/courses/{id}/groups and each roster
 *   what the student still owes         GET /api/receivables/students/{id}/balance
 */
function useReceiptExtras(receipt, skipGroup) {
  return useAsync(
    async (signal) => {
      const soft = (promise) => promise.catch(() => null);
      const studentId = receipt.studentId;
      const [detail, payment, balance] = await Promise.all([
        soft(userAdminApi.detail(studentId, { signal })),
        soft(paymentApi.get(receipt.paymentId, { signal })),
        soft(receivablesApi.balance(studentId, { signal })),
      ]);
      // Without VIEW_FINANCE (a guardian, or the adult student) the family's own figure answers instead.
      const owed = balance ?? (await soft(receivablesApi.familyBalance(studentId, { signal }).then((family) => ({ currency: family.currency, outstanding: family.totalOutstanding, creditOnAccount: family.creditOnAccount }))));
      let plan = payment?.subscriptionId ? await soft(subscriptionApi.get(payment.subscriptionId, { signal })) : null;
      if (!plan) plan = await soft(subscriptionApi.currentOf(studentId, { signal }));
      const course = plan ? await soft(courseApi.get(plan.courseId, { signal })) : null;
      const group = plan && !skipGroup ? await soft(groupOfStudent(plan.courseId, studentId, signal)) : null;
      return { detail, balance: owed, plan, course, group };
    },
    [receipt.id],
  );
}

function Line({ label, children }) {
  return (
    <div className="flex justify-between gap-6 border-b border-slate-200 py-1.5 text-sm last:border-0">
      <dt className="text-slate-600">{label}</dt>
      <dd className="text-end font-medium text-slate-900">{children}</dd>
    </div>
  );
}

/**
 * The receipt as it goes on paper: the school (name and logo), the receipt number and date, the student (name, phone, and the guardians of a minor), the course,
 * group and plan, the amount and method, what the payment covered, and what the student still owes. It is rendered into the print-only layer, so the page,
 * the sidebar and every button around it are not printed. The group is read from the course's rosters (which only owners, administrators and the group's
 * teacher may read); when the receipt is opened right after a registration, the group chosen there is passed in as `groupName`.
 */
export function PrintableReceipt({ receipt, studentName, groupName }) {
  const { t, formatCurrency, formatDate } = useI18n();
  const { currentSchool } = useTenant();
  const currency = useSchoolCurrency();
  const extras = useReceiptExtras(receipt, Boolean(groupName));
  const { detail, balance, plan, course, group } = extras.data ?? {};
  const snapshot = receipt.snapshot ?? {};
  const payment = snapshot.payment ?? {};
  const allocations = snapshot.allocations ?? [];
  const name = detail?.name ?? studentName ?? t('fees.studentId', 'Student #{id}', { id: receipt.studentId });
  const guardians = detail?.guardians ?? [];
  const date = (iso) => formatDate(iso, { day: 'numeric', month: 'long', year: 'numeric' });
  const money = (value) => formatCurrency(value, balance?.currency ?? currency);

  return (
    <article className="mx-auto max-w-3xl bg-white p-8 text-slate-900" aria-label={t('receipt.title', 'Receipt')}>
      <header className="flex items-start justify-between gap-6 border-b-2 border-slate-900 pb-4">
        <div className="flex items-center gap-4">
          {currentSchool && <SchoolLogo school={currentSchool} size="lg" />}
          <div>
            <p className="text-xl font-semibold">{currentSchool?.name ?? ''}</p>
            {currentSchool?.city && <p className="text-sm text-slate-600">{currentSchool.city}</p>}
          </div>
        </div>
        <div className="text-end">
          <p className="text-sm uppercase tracking-wide text-slate-600">{t('receipt.title', 'Receipt')}</p>
          <p className="font-mono text-lg font-semibold" dir="ltr">
            {receipt.number}
          </p>
          <p className="text-sm text-slate-700">{date(receipt.issuedAt)}</p>
        </div>
      </header>

      <section className="mt-5">
        <h2 className="mb-1 text-sm font-semibold uppercase tracking-wide text-slate-600">{t('receipt.student', 'Student')}</h2>
        <dl>
          <Line label={t('receipt.studentName', 'Name')}>{name}</Line>
          {detail?.phone && <Line label={t('common.phone', 'Phone')}><span dir="ltr">{detail.phone}</span></Line>}
          {guardians.length > 0 && (
            <Line label={t('receipt.guardians', 'Guardians')}>
              {guardians.map((guardian) => (
                <span key={guardian.userId} className="block">
                  {guardian.name}
                  {guardian.phone ? <span dir="ltr"> · {guardian.phone}</span> : null}
                </span>
              ))}
            </Line>
          )}
        </dl>
      </section>

      {plan && (
        <section className="mt-5">
          <h2 className="mb-1 text-sm font-semibold uppercase tracking-wide text-slate-600">{t('receipt.planSection', 'Course and plan')}</h2>
          <dl>
            <Line label={t('receipt.course', 'Course')}>{course?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: plan.courseId })}</Line>
            {(groupName || group) && <Line label={t('receipt.group', 'Group')}>{groupName ?? group.name}</Line>}
            <Line label={t('receipt.plan', 'Plan')}>{planTypeLabel(t, plan.type)}</Line>
            {plan.type === 'PACK' && <Line label={t('receipt.sessionsLeft', 'Sessions left')}>{sessionsLeftLabel(plan)}</Line>}
            <Line label={t('receipt.planDates', 'Dates')}>
              {formatDate(plan.startDate)} – {formatDate(plan.endDate)}
            </Line>
          </dl>
        </section>
      )}

      <section className="mt-5">
        <h2 className="mb-1 text-sm font-semibold uppercase tracking-wide text-slate-600">{t('receipt.paymentSection', 'Payment')}</h2>
        <dl>
          <Line label={t('fees.amount', 'Amount')}>
            <span className="text-lg font-semibold">{formatCurrency(receipt.amount, currency)}</span>
          </Line>
          <Line label={t('fees.method', 'Method')}>{paymentMethodLabels(t)[payment.method] ?? payment.method}</Line>
          <Line label={t('fees.paidOn', 'Paid on')}>{payment.paidAt ? date(payment.paidAt) : '—'}</Line>
        </dl>
      </section>

      <section className="mt-5">
        <h2 className="mb-1 text-sm font-semibold uppercase tracking-wide text-slate-600">{t('receipt.covers', 'This payment covered')}</h2>
        {allocations.length === 0 ? (
          <p className="text-sm text-slate-700">{t('receipt.noCharge', 'No charge yet — kept as credit on the account.')}</p>
        ) : (
          <ul className="divide-y divide-slate-200 border-y border-slate-200 text-sm">
            {allocations.map((allocation, index) => (
              <li key={`${allocation.chargeId}-${index}`} className="flex justify-between gap-6 py-1.5">
                <span>
                  {chargeTypeLabels(t)[allocation.chargeType] ?? allocation.chargeType} <span className="text-slate-500">#{allocation.chargeId}</span>
                </span>
                <span className="font-medium">{formatCurrency(allocation.amount, currency)}</span>
              </li>
            ))}
          </ul>
        )}
        {Number(snapshot.unallocatedCredit) > 0 && (
          <p className="mt-1 text-sm text-slate-700">{t('receipt.credit', 'Kept as credit on the account: {amount}', { amount: formatCurrency(snapshot.unallocatedCredit, currency) })}</p>
        )}
      </section>

      {balance && (
        <section className="mt-5 rounded border border-slate-300 px-4 py-3">
          <dl>
            <Line label={t('receipt.remaining', 'Remaining balance')}>
              <span className="text-lg font-semibold">{money(Number(balance.outstanding))}</span>
            </Line>
            {Number(balance.creditOnAccount) > 0 && <Line label={t('fees.credit', 'Credit on account')}>{money(Number(balance.creditOnAccount))}</Line>}
          </dl>
        </section>
      )}
    </article>
  );
}
