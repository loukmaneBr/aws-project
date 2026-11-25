import { useState } from 'react';
import { Plus, RefreshCw } from 'lucide-react';
import { subscriptionApi } from '@/api/subscriptionApi';
import { courseApi } from '@/api/courseApi';
import { PLAN_STATUS_TONE, planStatusLabel, planTypeLabel, sessionsLeftLabel } from '@/components/plans/labels';
import { plansOfStudent, useCourseNames } from '@/components/plans/lookups';
import { PlanTermsFields, initialTerms, termsBody, validateTerms } from '@/components/plans/PlanTerms';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { Select } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

/**
 * A student's plan (subscription-service): what they are on now, and — for someone holding MANAGE_SUBSCRIPTIONS — a way to
 * start a first plan or renew the current one. The server shows a plan to owners and administrators, the student, their
 * guardians, and a branch manager or front desk member holding MANAGE_SUBSCRIPTIONS or RECORD_PAYMENT (`canLookup`) — the two
 * capabilities that act on a plan by its id. Renewing needs that id, so it is offered only where the lookup works.
 * "Current" is the student's most recent plan; an owner or administrator also sees the others below it (the school-wide list
 * is theirs alone).
 */
export function StudentPlan({ studentId, isOwnerOrAdmin, canManage, canLookup = isOwnerOrAdmin, currency, onChanged }) {
  const { t, formatCurrency, formatDate } = useI18n();
  const toast = useToast();
  const [creating, setCreating] = useState(false);
  const [renewing, setRenewing] = useState(false);
  const plan = useAsync((signal) => (canLookup ? subscriptionApi.currentOf(studentId, { signal }) : Promise.resolve(null)), [studentId, canLookup]);
  const noPlan = plan.error?.status === 404;
  const current = plan.data;
  const others = useAsync(
    async (signal) => (isOwnerOrAdmin && current ? (await plansOfStudent(studentId, signal)).filter((other) => other.id !== current.id) : []),
    [studentId, isOwnerOrAdmin, current?.id],
  );
  const courseNames = useCourseNames([current?.courseId, ...(others.data ?? []).map((other) => other.courseId)]);
  const courseName = (id) => courseNames.data?.get(id) ?? t('timetable.unknownCourse', 'Course #{id}', { id });

  if (!canLookup && !canManage) return null;

  const renew = async () => {
    setRenewing(false);
    try {
      await subscriptionApi.renew(current.id);
      toast.success(t('plan.renewed', 'Plan renewed.'));
      plan.reload();
      onChanged?.();
    } catch (error) {
      toast.error(t('plan.renewFailed', 'Could not renew this plan.'), error.message);
    }
  };

  return (
    <Card>
      <CardHeader
        title={t('plan.title', 'Plan')}
        action={
          canManage && (
            <div className="flex flex-wrap gap-2">
              {current && (
                <Button size="sm" variant="outline" icon={RefreshCw} onClick={() => setRenewing(true)}>
                  {t('plan.renew', 'Renew')}
                </Button>
              )}
              <Button size="sm" icon={Plus} onClick={() => setCreating(true)}>
                {t('plan.new', 'New plan')}
              </Button>
            </div>
          )
        }
      />
      {!canLookup ? (
        <p className="text-sm text-slate-500">{t('plan.lookupAdminOnly', 'You can start a plan for this student. Looking up their current plan is for owners and administrators.')}</p>
      ) : plan.loading && plan.data === null && !plan.error ? (
        <Skeleton className="h-12 w-full" />
      ) : noPlan ? (
        <p className="text-sm text-slate-500">{t('plan.none', 'This student has no plan yet.')}</p>
      ) : plan.error ? (
        <p role="alert" className="text-sm text-danger-700 dark:text-danger-300">
          {plan.error.message}
        </p>
      ) : current ? (
        <>
          <p className="mb-3 font-medium text-slate-900">{courseName(current.courseId)}</p>
          <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <div>
              <dt className="text-xs text-slate-500">{planTypeLabel(t, current.type)}</dt>
              <dd className="mt-0.5">
                <Badge tone={PLAN_STATUS_TONE[current.status] ?? 'neutral'} dot>
                  {planStatusLabel(t, current.status)}
                </Badge>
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
          {(others.data ?? []).length > 0 && (
            <div className="mt-4 border-t border-slate-100 pt-3">
              <p className="mb-2 text-sm font-semibold text-slate-600">{t('plan.others', 'Their other plans')}</p>
              <ul className="space-y-1.5">
                {others.data.map((other) => (
                  <li key={other.id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
                    <span className="min-w-0 truncate text-slate-700">
                      {courseName(other.courseId)} · {planTypeLabel(t, other.type)} ·{' '}
                      <span dir="ltr">
                        {formatDate(other.startDate)} – {formatDate(other.endDate)}
                      </span>
                    </span>
                    <Badge tone={PLAN_STATUS_TONE[other.status] ?? 'neutral'} dot>
                      {planStatusLabel(t, other.status)}
                    </Badge>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </>
      ) : null}

      {canManage && (
        <>
          <NewPlanModal
            key={String(creating)}
            open={creating}
            studentId={studentId}
            onClose={() => setCreating(false)}
            onCreated={() => {
              setCreating(false);
              toast.success(t('plan.created', 'Plan created.'));
              plan.reload();
              onChanged?.();
            }}
          />
          <ConfirmDialog
            open={renewing}
            onClose={() => setRenewing(false)}
            onConfirm={renew}
            title={t('plan.renewTitle', 'Renew this plan?')}
            message={t('plan.renewMessage', 'A new plan of the same length and price starts when this one ends, and its charge is created.')}
            confirmLabel={t('plan.renew', 'Renew')}
          />
        </>
      )}
    </Card>
  );
}

function NewPlanModal({ open, studentId, onClose, onCreated }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const courses = useAsync((signal) => (open ? courseApi.list({ signal }) : Promise.resolve([])), [open]);
  const options = (courses.data ?? []).filter((course) => course.status === 'ACTIVE').map((course) => ({ value: String(course.id), label: course.name }));

  const required = t('form.required', 'This field is required');
  const form = useForm({ courseId: '', ...initialTerms() }, (v) => ({ courseId: v.courseId ? '' : required, ...validateTerms(v, t) }));

  const close = () => {
    if (!busy) onClose();
  };
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await subscriptionApi.create({ studentId, courseId: Number(v.courseId), ...termsBody(v) });
      onCreated();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });

  return (
    <Modal
      open={open}
      onClose={close}
      title={t('plan.new', 'New plan')}
      description={t('plan.newHint', 'The student is entitled to one course for the period. Its charge is created with it.')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="new-plan-form" loading={busy}>
            {t('plan.create', 'Create plan')}
          </Button>
        </>
      }
    >
      <form id="new-plan-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Select label={t('plan.course', 'Course')} required {...form.bind('courseId')} error={form.errors.courseId} placeholder={t('common.select', 'Select…')} options={options} />
        <PlanTermsFields form={form} />
      </form>
    </Modal>
  );
}
