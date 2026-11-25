import { useState } from 'react';
import { Check, Inbox, X } from 'lucide-react';
import { PlanTermsFields, initialTerms, termsBody, validateTerms } from '@/components/plans/PlanTerms';
import { planTypeLabel } from '@/components/plans/labels';
import { unique, useCourseNames, useUserNames } from '@/components/plans/lookups';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Select } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { useAsync } from '@/hooks/useAsync';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';
import { subscriptionApi } from '@/api/subscriptionApi';
import { renewalRequestApi } from '@/api/renewalRequestApi';

const STATUS_TONE = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'neutral' };

/**
 * What families have asked for: a renewal of a plan they have, or a first plan for a course they have none for. Approving
 * a renewal needs nothing more (the plan is cloned: same length and price, starting when it ends); approving a first plan
 * needs the admin's terms, because the family only names the course. Rejecting just closes the ask. Owners and
 * administrators only — the server refuses everyone else, front desk included.
 */
export function RequestsTab({ onChanged }) {
  const { t, formatDate, formatCurrency } = useI18n();
  const currency = useSchoolCurrency();
  const toast = useToast();
  const [status, setStatus] = useState('PENDING');
  const requests = useAsync((signal) => renewalRequestApi.list({ status, signal }), [status]);
  const rows = requests.data ?? [];
  const [approving, setApproving] = useState(null); // a first-plan request
  const [confirming, setConfirming] = useState(null); // { request, action: 'approve' | 'reject' } for a renewal, or a rejection

  // A renewal names a plan, not a course: read the plan to say which course and what the renewal would repeat.
  const planIds = unique(rows.map((row) => row.subscriptionId));
  const plans = useAsync(
    async (signal) => new Map((await Promise.all(planIds.map((id) => subscriptionApi.get(id, { signal }).then((plan) => [id, plan], () => null)))).filter(Boolean)),
    [planIds.join(',')],
  );
  const courseOf = (row) => row.courseId ?? plans.data?.get(row.subscriptionId)?.courseId;
  const courseNames = useCourseNames(rows.map(courseOf));
  const userNames = useUserNames(rows.flatMap((row) => [row.studentId, row.requestedByUserId]));
  const userName = (id) => userNames.data?.get(id) ?? `#${id}`;
  const dateTime = (iso) => formatDate(iso, { day: 'numeric', month: 'short', year: 'numeric' });

  const decide = async ({ request, action }) => {
    try {
      if (action === 'approve') await renewalRequestApi.approve(request.id);
      else await renewalRequestApi.reject(request.id);
      toast.success(action === 'approve' ? t('planRequests.approved', 'Request approved. The plan and its charge are created.') : t('planRequests.rejected', 'Request rejected.'));
      requests.reload();
      onChanged?.();
    } catch (failure) {
      toast.error(t('planRequests.failed', 'That could not be done.'), failure.message);
    }
  };

  return (
    <>
      <div className="mb-4 max-w-xs">
        <Select
          aria-label={t('common.status', 'Status')}
          value={status}
          onChange={(event) => setStatus(event.target.value)}
          options={[
            { value: 'PENDING', label: t('changeRequests.pending', 'Pending') },
            { value: 'APPROVED', label: t('changeRequests.approved', 'Approved') },
            { value: 'REJECTED', label: t('changeRequests.rejected', 'Rejected') },
            { value: '', label: t('common.all', 'All') },
          ]}
        />
      </div>
      <AsyncView state={requests}>
        {(list) =>
          list.length === 0 ? (
            <Card>
              <EmptyState icon={Inbox} title={t('planRequests.empty', 'No requests')} description={t('planRequests.emptyHint', 'When a family asks for a plan or a renewal it shows up here.')} />
            </Card>
          ) : (
            <ul className="space-y-3">
              {list.map((request) => {
                const plan = plans.data?.get(request.subscriptionId);
                const course = courseNames.data?.get(courseOf(request));
                return (
                  <li key={request.id}>
                    <Card>
                      <div className="flex flex-wrap items-start justify-between gap-3">
                        <div className="min-w-0">
                          <div className="flex flex-wrap items-center gap-2">
                            <Badge tone={request.firstPlan ? 'info' : 'secondary'}>{request.firstPlan ? t('planRequests.firstPlan', 'First plan') : t('planRequests.renewal', 'Renewal')}</Badge>
                            <Badge tone={STATUS_TONE[request.status]} dot>
                              {{ PENDING: t('changeRequests.pending', 'Pending'), APPROVED: t('changeRequests.approved', 'Approved'), REJECTED: t('changeRequests.rejected', 'Rejected') }[request.status]}
                            </Badge>
                          </div>
                          <p className="mt-2 font-medium text-slate-900">{userName(request.studentId)}</p>
                          <p className="text-sm text-slate-600">{course ?? (courseOf(request) ? t('timetable.unknownCourse', 'Course #{id}', { id: courseOf(request) }) : '—')}</p>
                          {plan && (
                            <p className="text-sm text-slate-500" dir="ltr">
                              {t('planRequests.currentPlan', 'Current plan')}: {planTypeLabel(t, plan.type)} · {formatDate(plan.startDate)} – {formatDate(plan.endDate)} · {formatCurrency(plan.price, currency)}
                            </p>
                          )}
                          <p className="mt-1 text-xs text-slate-500">
                            {t('planRequests.requestedBy', 'Asked by {name} on {date}', { name: userName(request.requestedByUserId), date: dateTime(request.createdAt) })}
                          </p>
                        </div>
                        {request.status === 'PENDING' && (
                          <div className="flex shrink-0 gap-2">
                            <Button size="sm" variant="outline" icon={X} onClick={() => setConfirming({ request, action: 'reject' })}>
                              {t('changeRequests.reject', 'Reject')}
                            </Button>
                            <Button size="sm" icon={Check} onClick={() => (request.firstPlan ? setApproving(request) : setConfirming({ request, action: 'approve' }))}>
                              {t('changeRequests.approve', 'Approve')}
                            </Button>
                          </div>
                        )}
                      </div>
                    </Card>
                  </li>
                );
              })}
            </ul>
          )
        }
      </AsyncView>

      <ConfirmDialog
        open={Boolean(confirming)}
        onClose={() => setConfirming(null)}
        tone={confirming?.action === 'approve' ? 'primary' : 'danger'}
        title={confirming?.action === 'approve' ? t('planRequests.approveRenewalTitle', 'Approve this renewal?') : t('planRequests.rejectTitle', 'Reject this request?')}
        message={
          confirming?.action === 'approve'
            ? t('planRequests.approveRenewalMessage', 'A new plan of the same length and price starts when the current one ends, and its charge is created.')
            : t('planRequests.rejectMessage', 'The family is told it was not granted. Nothing is created.')
        }
        confirmLabel={confirming?.action === 'approve' ? t('changeRequests.approve', 'Approve') : t('changeRequests.reject', 'Reject')}
        onConfirm={() => {
          const target = confirming;
          setConfirming(null);
          decide(target);
        }}
      />
      <ApproveFirstPlanModal
        key={approving?.id ?? 'none'}
        open={Boolean(approving)}
        request={approving}
        studentName={approving ? userName(approving.studentId) : ''}
        courseName={approving ? (courseNames.data?.get(approving.courseId) ?? `#${approving.courseId}`) : ''}
        onClose={() => setApproving(null)}
        onApproved={() => {
          setApproving(null);
          toast.success(t('planRequests.approved', 'Request approved. The plan and its charge are created.'));
          requests.reload();
          onChanged?.();
        }}
      />
    </>
  );
}

/** A first-plan ask only names the course; the terms are the school's to set, with the same rules as "New plan". */
function ApproveFirstPlanModal({ open, request, studentName, courseName, onClose, onApproved }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const form = useForm(initialTerms(), (v) => validateTerms(v, t));
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await renewalRequestApi.approve(request.id, termsBody(v));
      onApproved();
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
      title={t('planRequests.approveFirstTitle', 'Approve a first plan')}
      description={t('planRequests.approveFirstHint', '{name} asked for {course}. Set the terms; the plan and its charge are created.', { name: studentName, course: courseName })}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="approve-plan-form" loading={busy}>
            {t('planRequests.approveCreate', 'Approve and create the plan')}
          </Button>
        </>
      }
    >
      <form id="approve-plan-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <PlanTermsFields form={form} />
      </form>
    </Modal>
  );
}
