import { useState } from 'react';
import { Plus, RefreshCw, Ticket } from 'lucide-react';
import { subscriptionApi } from '@/api/subscriptionApi';
import { enrollmentApi } from '@/api/enrollmentApi';
import { PLAN_STATUS_TONE, planStatusLabel, planTypeLabel, sessionsLeftLabel } from '@/components/plans/labels';
import { useCourseNames } from '@/components/plans/lookups';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Select } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { PersonCell } from '@/components/ui/PersonCell';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useFamilyChildren } from '@/hooks/useFamilyChildren';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';
import { todayISO } from '@/utils/dates';

/**
 * A student's plan, or a parent's view of their children's plans (subscription-service). The server shows a plan only to the
 * student and their guardians, and only the most recent one. A family cannot change a plan itself: it can ask the school to
 * renew it, or to start one for a course the student has none for, and the school decides — the family is notified.
 *
 * `GET /api/subscriptions/student/{id}` answers with the student's single most recent plan (newest created, whatever its course);
 * there is no endpoint that lists a student's other plans to a family, so only that one can be shown. Its 404 "Subscription for
 * student not found" is the server's way of saying the student has no plan at all — an empty result, not a failure. Any other
 * 404 (a missing route, say) and every other error is shown as an error with a retry, never as "no plan". A parent sees the
 * child picked in the top bar, and the server refuses a child who is not theirs (403).
 */
export default function MyPlansPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isParent = user.apiRole === 'PARENT';
  const children = useFamilyChildren();

  return (
    <>
      <PageHeader
        title={t('myPlans.title', 'My plans')}
        description={isParent ? t('myPlans.parentHint', "Your children's plans. Ask the school to renew one or to start a new one.") : t('myPlans.studentHint', 'Your plan. Ask the school to renew it or to start a new one.')}
      />
      {isParent ? (
        <AsyncView state={children} rows={2}>
          {(rows) =>
            rows.length === 0 ? (
              <Card>
                <EmptyState icon={Ticket} title={t('myCourses.noChildren', 'No children are linked to your account yet.')} />
              </Card>
            ) : (
              <div className="space-y-6">
                {rows.map((child) => (
                  <section key={child.studentId} aria-label={child.name} className="space-y-3">
                    <PersonCell name={child.name} />
                    <PlanBlock studentId={child.studentId} />
                  </section>
                ))}
              </div>
            )
          }
        </AsyncView>
      ) : (
        <PlanBlock studentId={user.apiUserId} />
      )}
    </>
  );
}

function PlanBlock({ studentId }) {
  const { t, formatDate, formatCurrency } = useI18n();
  const currency = useSchoolCurrency();
  const toast = useToast();
  const [renewing, setRenewing] = useState(false);
  const [asking, setAsking] = useState(false);
  const plan = useAsync((signal) => subscriptionApi.currentOf(studentId, { signal }), [studentId]);
  // The server's own "this student has no plan" — told apart from any other 404 by its message.
  const noPlan = plan.error?.status === 404 && /Subscription for student/i.test(plan.error.detail ?? '');
  const current = plan.data;
  const courseNames = useCourseNames([current?.courseId]);

  const renew = async () => {
    setRenewing(false);
    try {
      await subscriptionApi.renew(current.id);
      toast.success(t('myPlans.renewalAsked', 'Renewal requested.'), t('myPlans.willConfirm', 'The school will confirm shortly, and you will be notified.'));
    } catch (failure) {
      toast.error(failure.status === 409 ? t('myPlans.alreadyAsked', 'You already asked for this.') : t('myPlans.askFailed', 'That could not be sent.'), failure.status === 409 ? t('myPlans.willConfirm', 'The school will confirm shortly, and you will be notified.') : failure.message);
    }
  };

  return (
    <Card>
      <CardHeader
        title={t('myPlans.latest', 'Most recent plan')}
        action={
          <div className="flex flex-wrap gap-2">
            {current && (
              <Button size="sm" variant="outline" icon={RefreshCw} onClick={() => setRenewing(true)}>
                {t('myPlans.askRenewal', 'Ask for a renewal')}
              </Button>
            )}
            <Button size="sm" icon={Plus} onClick={() => setAsking(true)}>
              {t('myPlans.askPlan', 'Ask for a plan')}
            </Button>
          </div>
        }
      />
      {plan.loading && plan.data === null && !plan.error ? (
        <Skeleton className="h-12 w-full" />
      ) : noPlan ? (
        <p className="text-sm text-slate-500">{t('myPlans.none', 'No plan yet. You can ask the school to start one.')}</p>
      ) : plan.error ? (
        <ErrorState error={plan.error} onRetry={plan.reload} className="py-8" />
      ) : current ? (
        <>
          <p className="mb-3 font-medium text-slate-900">
            {current.courseId == null ? t('myPlans.anyCourse', 'All courses') : courseNames.data?.get(current.courseId) ?? t('timetable.unknownCourse', 'Course #{id}', { id: current.courseId })}
          </p>
          <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <div>
              <dt className="text-xs text-slate-500">{planTypeLabel(t, current.type)}</dt>
              <dd className="mt-0.5">
                <Badge tone={PLAN_STATUS_TONE[current.status] ?? 'neutral'} dot>
                  {planStatusLabel(t, current.status)}
                </Badge>
                {current.startDate > todayISO() && <p className="mt-1 text-xs text-slate-500">{t('myPlans.startsOn', 'Starts on {date}', { date: formatDate(current.startDate) })}</p>}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-slate-500">{t('plan.period', 'Period')}</dt>
              <dd className="font-semibold text-slate-900" dir="ltr">
                {formatDate(current.startDate)} – {formatDate(current.endDate)}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-slate-500">{t('plan.sessions', 'Sessions left')}</dt>
              <dd className="font-semibold text-slate-900">{sessionsLeftLabel(current)}</dd>
            </div>
            <div>
              <dt className="text-xs text-slate-500">{t('plan.price', 'Price')}</dt>
              <dd className="font-semibold text-slate-900">{formatCurrency(current.price, currency)}</dd>
            </div>
          </dl>
        </>
      ) : null}
      <p className="mt-4 text-xs text-slate-500">{t('myPlans.footnote', 'The school decides on every request and tells you. Only the most recent plan is shown.')}</p>

      <ConfirmDialog
        open={renewing}
        onClose={() => setRenewing(false)}
        onConfirm={renew}
        tone="primary"
        title={t('myPlans.renewTitle', 'Ask the school to renew this plan?')}
        message={t('myPlans.renewMessage', 'A new plan of the same length and price would start when this one ends. The school confirms it first.')}
        confirmLabel={t('myPlans.askRenewal', 'Ask for a renewal')}
      />
      <AskPlanModal key={`ask-${asking}`} open={asking} studentId={studentId} onClose={() => setAsking(false)} onAsked={() => {
        setAsking(false);
        toast.success(t('myPlans.planAsked', 'Plan requested.'), t('myPlans.willConfirm', 'The school will confirm shortly, and you will be notified.'));
      }} />
    </Card>
  );
}

/** A family names the course; the school sets the terms. The choices are the courses the student is enrolled in. */
function AskPlanModal({ open, studentId, onClose, onAsked }) {
  const { t } = useI18n();
  const [courseId, setCourseId] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const courses = useAsync((signal) => (open ? enrollmentApi.coursesOfStudent(studentId, { signal }) : Promise.resolve([])), [open, studentId]);
  const options = (courses.data ?? []).map((course) => ({ value: String(course.id), label: course.name }));
  const close = () => !busy && onClose();
  const submit = async (event) => {
    event.preventDefault();
    if (!courseId) return;
    setBusy(true);
    setFailure(null);
    try {
      await subscriptionApi.requestPlan({ studentId, courseId: Number(courseId) });
      onAsked();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open={open}
      onClose={close}
      title={t('myPlans.askPlan', 'Ask for a plan')}
      description={t('myPlans.askPlanHint', 'Choose the course. The school sets the sessions, dates and price, and confirms with you.')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="ask-plan-form" loading={busy} disabled={!courseId}>
            {t('myPlans.send', 'Send request')}
          </Button>
        </>
      }
    >
      <form id="ask-plan-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        {courses.data && options.length === 0 ? (
          <p className="text-sm text-slate-600">{t('myPlans.noCourses', 'Not enrolled in any course yet, so there is nothing to ask a plan for.')}</p>
        ) : (
          <Select label={t('plan.course', 'Course')} required value={courseId} onChange={(event) => setCourseId(event.target.value)} placeholder={t('common.select', 'Select…')} options={options} />
        )}
      </form>
    </Modal>
  );
}
