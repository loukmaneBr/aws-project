import { useState } from 'react';
import { Check, ClipboardList, Lock, X } from 'lucide-react';
import { sessionApi } from '@/api/sessionApi';
import { changeRequestApi } from '@/api/changeRequestApi';
import { userLookupApi } from '@/api/userLookupApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Select } from '@/components/ui/Input';
import { ConfirmDialog } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { hasCapability, isAdminLevel } from '@/utils/permissions';

const TYPE_TONE = { CANCEL: 'danger', RESCHEDULE: 'warning', SUBSTITUTION: 'info' };
const typeLabels = (t) => ({
  CANCEL: t('changeRequests.cancel', 'Cancel'),
  RESCHEDULE: t('changeRequests.reschedule', 'Reschedule'),
  SUBSTITUTION: t('changeRequests.substitution', 'Substitution'),
});
const STATUS_TONE = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'neutral' };
const statusLabels = (t) => ({
  PENDING: t('changeRequests.pending', 'Pending'),
  APPROVED: t('changeRequests.approved', 'Approved'),
  REJECTED: t('changeRequests.rejected', 'Rejected'),
});

/**
 * Teachers file cancel/reschedule/substitution requests against their own session; this is the review side —
 * needs DECIDE_CHANGE_REQUESTS. Session and teacher names are resolved for display where the backend allows
 * it (session reads are open; a teacher's name only resolves for an owner/administrator, since `GET /api/users/{id}`
 * has no capability escape — a capability-holding branch manager/staff member sees "Teacher #id" instead, which
 * is a real backend gap, not a bug here).
 */
export default function ChangeRequestsPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isOwnerOrAdmin = isAdminLevel(user);
  const canView = hasCapability(user, 'DECIDE_CHANGE_REQUESTS');

  if (!canView) {
    return (
      <>
        <PageHeader title={t('changeRequests.title', 'Change requests')} />
        <Card>
          <EmptyState icon={Lock} title={t('changeRequests.noAccess', 'Not available to your account')} description={t('changeRequests.noAccessHint', 'Deciding change requests needs the "Decide change requests" capability.')} />
        </Card>
      </>
    );
  }

  return <ChangeRequestsContent isOwnerOrAdmin={isOwnerOrAdmin} />;
}

function ChangeRequestsContent({ isOwnerOrAdmin }) {
  const { t, formatDate } = useI18n();
  const toast = useToast();
  const [status, setStatus] = useState('PENDING');
  const requests = useAsync((signal) => changeRequestApi.list({ status: status || undefined, signal }), [status]);
  const [deciding, setDeciding] = useState(null); // { request, action: 'approve' | 'reject' }

  const sessionIds = [...new Set((requests.data ?? []).map((row) => row.sessionId))];
  const sessions = useAsync(
    async (signal) => {
      const entries = await Promise.all(sessionIds.map((id) => sessionApi.get(id, { signal }).catch(() => null)));
      return new Map(sessionIds.map((id, index) => [id, entries[index]]));
    },
    [sessionIds.join(',')],
  );

  const teacherIds = [...new Set((requests.data ?? []).flatMap((row) => [row.requestedByUserId, row.proposedTeacherId].filter(Boolean)))];
  const teacherNames = useAsync(
    async (signal) => {
      if (!isOwnerOrAdmin || teacherIds.length === 0) return new Map();
      const entries = await Promise.all(teacherIds.map((id) => userLookupApi.getUser(id, { signal }).catch(() => null)));
      return new Map(teacherIds.map((id, index) => [id, entries[index]?.name]).filter(([, name]) => name));
    },
    [isOwnerOrAdmin, teacherIds.join(',')],
  );
  const teacherLabel = (id) => teacherNames.data?.get(id) ?? t('changeRequests.teacherId', 'Teacher #{id}', { id });
  const dateTime = (iso) => formatDate(iso, { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });

  const act = async ({ request, action }) => {
    try {
      if (action === 'approve') await changeRequestApi.approve(request.id);
      else await changeRequestApi.reject(request.id);
      toast.success(action === 'approve' ? t('changeRequests.approvedToast', 'Change request approved.') : t('changeRequests.rejectedToast', 'Change request rejected.'));
      requests.reload();
    } catch (failure) {
      toast.error(t('changeRequests.actionFailed', 'That could not be done.'), failure.message);
    }
  };

  return (
    <>
      <PageHeader title={t('changeRequests.title', 'Change requests')} description={t('changeRequests.subtitle', "Teachers' cancel, reschedule and substitution requests — approving applies the change immediately.")} />
      <div className="mb-4 max-w-xs">
        <Select
          aria-label={t('common.status', 'Status')}
          value={status}
          onChange={(event) => setStatus(event.target.value)}
          options={[
            { value: 'PENDING', label: statusLabels(t).PENDING },
            { value: 'APPROVED', label: statusLabels(t).APPROVED },
            { value: 'REJECTED', label: statusLabels(t).REJECTED },
            { value: '', label: t('common.all', 'All') },
          ]}
        />
      </div>
      <AsyncView state={requests}>
        {(rows) =>
          rows.length === 0 ? (
            <EmptyState icon={ClipboardList} title={t('changeRequests.empty', 'No change requests')} description={t('changeRequests.emptyHint', 'Nothing here for this filter.')} />
          ) : (
            <ul className="space-y-3">
              {rows.map((request) => {
                const session = sessions.data?.get(request.sessionId);
                return (
                  <li key={request.id}>
                    <Card>
                      <div className="flex flex-wrap items-start justify-between gap-3">
                        <div className="min-w-0">
                          <div className="flex flex-wrap items-center gap-2">
                            <Badge tone={TYPE_TONE[request.type]}>{typeLabels(t)[request.type]}</Badge>
                            <Badge tone={STATUS_TONE[request.status]} dot>
                              {statusLabels(t)[request.status]}
                            </Badge>
                          </div>
                          <p className="mt-2 font-medium text-slate-900">
                            {session?.courseName ?? t('changeRequests.sessionId', 'Session #{id}', { id: request.sessionId })}
                          </p>
                          {session?.startTime && <p className="text-sm text-slate-500">{dateTime(session.startTime)}</p>}
                          <p className="mt-1 text-sm text-slate-600">{t('changeRequests.requestedBy', 'Requested by {name}', { name: teacherLabel(request.requestedByUserId) })}</p>
                          {request.type === 'RESCHEDULE' && request.proposedStartTime && (
                            <p className="text-sm text-slate-600">{t('changeRequests.proposedTime', 'Proposed: {time}', { time: dateTime(request.proposedStartTime) })}</p>
                          )}
                          {request.type === 'SUBSTITUTION' && request.proposedTeacherId && (
                            <p className="text-sm text-slate-600">{t('changeRequests.proposedTeacher', 'Proposed substitute: {name}', { name: teacherLabel(request.proposedTeacherId) })}</p>
                          )}
                          {request.note && <p className="mt-1 text-sm italic text-slate-500">“{request.note}”</p>}
                        </div>
                        {request.status === 'PENDING' && (
                          <div className="flex shrink-0 gap-2">
                            <Button size="sm" variant="outline" icon={X} onClick={() => setDeciding({ request, action: 'reject' })}>
                              {t('changeRequests.reject', 'Reject')}
                            </Button>
                            <Button size="sm" icon={Check} onClick={() => setDeciding({ request, action: 'approve' })}>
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
        open={Boolean(deciding)}
        onClose={() => setDeciding(null)}
        tone={deciding?.action === 'approve' ? 'primary' : 'danger'}
        title={deciding?.action === 'approve' ? t('changeRequests.approveTitle', 'Approve this request?') : t('changeRequests.rejectTitle', 'Reject this request?')}
        message={deciding ? decisionMessage(t, deciding) : ''}
        confirmLabel={deciding?.action === 'approve' ? t('changeRequests.approve', 'Approve') : t('changeRequests.reject', 'Reject')}
        onConfirm={() => {
          const target = deciding;
          setDeciding(null);
          act(target);
        }}
      />
    </>
  );
}

function decisionMessage(t, { request, action }) {
  if (action === 'reject') return t('changeRequests.rejectMessage', 'The teacher keeps their original session. This cannot be undone.');
  switch (request.type) {
    case 'CANCEL':
      return t('changeRequests.approveCancelMessage', 'This cancels the session immediately.');
    case 'RESCHEDULE':
      return t('changeRequests.approveRescheduleMessage', 'This moves the session to the proposed time immediately.');
    case 'SUBSTITUTION':
      return t('changeRequests.approveSubstitutionMessage', 'This assigns the proposed substitute teacher immediately.');
    default:
      return '';
  }
}
