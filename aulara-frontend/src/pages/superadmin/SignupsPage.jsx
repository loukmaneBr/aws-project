import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { BadgeCheck, CheckCircle2, Inbox, MailCheck, XCircle } from 'lucide-react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { DataTable } from '@/components/ui/DataTable';
import { Textarea } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { ReasonDialog } from '@/components/ui/ReasonDialog';
import { Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

/**
 * Super Admin: review new schools that signed up on their own (PA-09 .. PA-11). A school whose owner confirmed their email
 * waits here, inert, for a decision; approving it starts its trial and emails the owner, rejecting it removes it and
 * tells the owner why. "Unverified" lists signups that never confirmed their email, where the platform can vouch instead.
 */
export default function SignupsPage() {
  const { t, formatDateTime } = useI18n();
  const toast = useToast();
  // A notification can open the Unverified tab directly (/app/signups?state=UNVERIFIED).
  const [params] = useSearchParams();
  const [state, setState] = useState(params.get('state') === 'UNVERIFIED' ? 'UNVERIFIED' : 'AWAITING_REVIEW');
  const queue = useAsync((signal) => platformConsoleApi.signupQueue(state, { signal }), [state]);
  // How many requests wait in each tab (the platform statistics already count them), refreshed whenever the list is.
  const counts = useAsync((signal) => platformConsoleApi.stats({ signal }), [queue.data]);
  const [approving, setApproving] = useState(null);
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [rejecting, setRejecting] = useState(null);
  const [vouching, setVouching] = useState(null);

  const approve = async () => {
    setBusy(true);
    try {
      await platformConsoleApi.approveSignup(approving.organizationId, note.trim());
      toast.success(t('signup.approvedDone', '{name} is approved and now on a trial.', { name: approving.name }));
      setApproving(null);
      setNote('');
      queue.reload();
    } catch (error) {
      toast.error(t('signup.decisionFailed', 'The decision could not be saved.'), error.message);
    } finally {
      setBusy(false);
    }
  };

  const columns = [
    {
      key: 'name',
      header: t('school.name', 'School name'),
      render: (row) => (
        <div className="min-w-0">
          <p className="truncate font-medium text-slate-900">{row.name}</p>
          <p className="truncate text-xs text-slate-500" dir="ltr">{row.slug}</p>
        </div>
      ),
    },
    { key: 'ownerEmail', header: t('school.ownerEmail', 'Owner’s email'), render: (row) => <span dir="ltr">{row.ownerEmail ?? '—'}</span> },
    { key: 'timezone', header: t('school.timezone', 'Time zone'), render: (row) => <span dir="ltr">{row.timezone}</span> },
    { key: 'createdAt', header: t('signup.submitted', 'Submitted'), sortValue: (row) => row.createdAt, render: (row) => formatDateTime(row.createdAt) },
    {
      key: 'state',
      header: t('signup.email', 'Email'),
      render: (row) =>
        row.emailVerifiedAt ? (
          <Badge tone="success" dot>{t('signup.verifiedOn', 'Verified {date}', { date: formatDateTime(row.emailVerifiedAt) })}</Badge>
        ) : (
          <Badge tone="warning" dot>{t('signup.notVerified', 'Not verified')}</Badge>
        ),
    },
  ];

  const tabs = [
    { id: 'AWAITING_REVIEW', label: t('signup.tab.awaiting', 'Awaiting review'), count: counts.data?.pendingReview },
    { id: 'UNVERIFIED', label: t('signup.tab.unverified', 'Unverified'), count: counts.data?.unverifiedSignups },
  ];

  const actions = (row) =>
    row.state === 'AWAITING_REVIEW'
      ? [
          { label: t('signup.approve', 'Approve'), icon: CheckCircle2, onClick: () => { setNote(''); setApproving(row); } },
          { label: t('signup.reject', 'Reject'), icon: XCircle, tone: 'danger', onClick: () => setRejecting(row) },
        ]
      : [
          { label: t('signup.vouch', 'Mark email as verified'), icon: MailCheck, onClick: () => setVouching(row) },
          { label: t('signup.reject', 'Reject'), icon: XCircle, tone: 'danger', onClick: () => setRejecting(row) },
        ];

  return (
    <>
      <PageHeader
        title={t('signup.title', 'Signup requests')}
        description={t('signup.pageHintRequests', 'Schools that asked to join. Nothing goes live until you approve it; refusing removes the request and tells the owner why.')}
      />
      <Tabs tabs={tabs} value={state} onChange={setState} variant="pills" label={t('signup.title', 'Signup requests')} className="mb-5" />

      <AsyncView state={queue} rows={3}>
        {(rows) => (
          <DataTable
            caption={t('signup.title', 'Signup requests')}
            columns={columns}
            data={rows}
            rowKey="organizationId"
            searchPlaceholder={t('signup.search', 'Search signups…')}
            rowActions={actions}
            pageSize={8}
            emptyIcon={state === 'AWAITING_REVIEW' ? BadgeCheck : Inbox}
            emptyTitle={state === 'AWAITING_REVIEW' ? t('signup.emptyAwaiting', 'Nothing is waiting for review') : t('signup.emptyUnverified', 'No unverified signups')}
            emptyDescription={state === 'AWAITING_REVIEW' ? t('signup.emptyAwaitingHint', 'New requests appear here once the owner confirms their email.') : t('signup.emptyUnverifiedHint', 'Signups that never confirm their email are removed automatically after a few days.')}
          />
        )}
      </AsyncView>

      <Modal
        open={Boolean(approving)}
        onClose={busy ? undefined : () => setApproving(null)}
        size="sm"
        title={t('signup.approveTitle', 'Approve this school?')}
        description={t('signup.approveMessage', '{name} goes live on a trial, its owner can sign in, and they get an email.', { name: approving?.name })}
        footer={
          <>
            <Button variant="outline" onClick={() => setApproving(null)} disabled={busy}>{t('common.cancel', 'Cancel')}</Button>
            <Button loading={busy} onClick={approve}>{t('signup.approve', 'Approve')}</Button>
          </>
        }
      >
        <Textarea label={t('signup.noteOptional', 'Note (optional)')} rows={3} maxLength={500} value={note} onChange={(event) => setNote(event.target.value)} />
      </Modal>

      <ReasonDialog
        open={Boolean(rejecting)}
        onClose={() => setRejecting(null)}
        title={t('signup.rejectTitle', 'Reject this signup?')}
        message={t('signup.rejectMessage', '{name} is removed and its owner is emailed the reason.', { name: rejecting?.name })}
        label={t('signup.rejectReason', 'Reason (sent to the owner)')}
        confirmLabel={t('signup.reject', 'Reject')}
        onSubmit={async (reason) => {
          await platformConsoleApi.rejectSignup(rejecting.organizationId, reason);
          toast.success(t('signup.rejectedDone', '{name} was rejected.', { name: rejecting.name }));
          queue.reload();
        }}
      />

      <ConfirmDialog
        open={Boolean(vouching)}
        onClose={() => setVouching(null)}
        tone="primary"
        title={t('signup.vouchTitle', 'Mark the email as verified?')}
        message={t('signup.vouchMessage', 'Use this only when you are sure the owner controls {email}. The signup then moves on to review.', { email: vouching?.ownerEmail ?? '' })}
        confirmLabel={t('signup.vouch', 'Mark email as verified')}
        onConfirm={async () => {
          const target = vouching;
          setVouching(null);
          try {
            await platformConsoleApi.verifySignup(target.organizationId);
            toast.success(t('signup.vouched', 'Email marked as verified.'));
            queue.reload();
          } catch (error) {
            toast.error(t('signup.decisionFailed', 'The decision could not be saved.'), error.message);
          }
        }}
      />
    </>
  );
}
