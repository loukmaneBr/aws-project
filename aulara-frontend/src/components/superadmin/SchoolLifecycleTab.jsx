import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Ban, EyeOff, Flame, RotateCcw, ShieldCheck, Star, UserPlus } from 'lucide-react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { platformOrganizationApi } from '@/api/platformOrganizationApi';
import { SchoolStatusBadge } from '@/components/superadmin/platformUi';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { Input, Switch } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { ReasonDialog } from '@/components/ui/ReasonDialog';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

function Row({ label, children }) {
  return (
    <div className="flex items-start justify-between gap-4 border-b border-slate-100 py-2.5 text-sm last:border-0">
      <dt className="text-slate-500">{label}</dt>
      <dd className="min-w-0 text-end font-medium text-slate-900">{children ?? '—'}</dd>
    </div>
  );
}

/** PA-06 / PA-20 / PA-23 / PA-24: suspend and reactivate, directory control, the owner, offboarding and purge. */
export function SchoolLifecycleTab({ overview, onChanged }) {
  const { t, formatDate, formatDateTime } = useI18n();
  const toast = useToast();
  const navigate = useNavigate();
  const { organization: org, lifecycle, owner } = overview;
  const [dialog, setDialog] = useState(null);
  const [ownerForm, setOwnerForm] = useState({ name: '', email: '', password: '' });
  const [ownerError, setOwnerError] = useState('');
  const [busy, setBusy] = useState(false);
  const [purgeText, setPurgeText] = useState('');

  const close = () => {
    setDialog(null);
    setOwnerError('');
    setPurgeText('');
  };
  // `reload: false` is for a school that no longer exists (purged): there is nothing to read again.
  const run = async (action, message, { reload = true } = {}) => {
    setBusy(true);
    try {
      await action();
      toast.success(message);
      if (reload) onChanged();
      return true;
    } catch (error) {
      toast.error(t('billing.failed', 'We could not save that change.'), error.message);
      return false;
    } finally {
      setBusy(false);
    }
  };

  const suspended = org.status === 'SUSPENDED';
  const archived = org.status === 'ARCHIVED';
  const canToggle = !archived && org.status !== 'PENDING_VERIFICATION';

  const submitOwner = async () => {
    if (!ownerForm.name.trim() || !/^\S+@\S+\.\S+$/.test(ownerForm.email) || ownerForm.password.length < 8) {
      setOwnerError(t('school.ownerInvalid', 'Enter a name, a valid email and a password of at least 8 characters.'));
      return;
    }
    setBusy(true);
    try {
      await platformOrganizationApi.provisionOwner(org.id, ownerForm);
      toast.success(t('school.ownerAdded', 'Owner added.'));
      setOwnerForm({ name: '', email: '', password: '' });
      setDialog(null);
      onChanged();
    } catch (error) {
      setOwnerError(error.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="grid gap-6 lg:grid-cols-2">
      <Card>
        <CardHeader title={t('lifecycle.access', 'Access')} description={t('lifecycle.accessHint', 'Suspending blocks every sign-in at this school. Nothing is deleted.')} />
        <div className="flex flex-wrap items-center gap-3">
          <SchoolStatusBadge status={org.status} />
          {canToggle &&
            (suspended ? (
              <Button size="sm" icon={RotateCcw} onClick={() => setDialog('reactivate')}>
                {t('schools.reactivate', 'Reactivate')}
              </Button>
            ) : (
              <Button size="sm" variant="outline" icon={Ban} onClick={() => setDialog('suspend')}>
                {t('schools.suspend', 'Suspend')}
              </Button>
            ))}
        </div>
      </Card>

      <Card>
        <CardHeader title={t('school.directory', 'Public directory')} description={t('lifecycle.directoryHint', 'The owner opts in; the platform can still hide or feature a school.')} />
        <dl className="mb-4">
          <Row label={t('lifecycle.ownerChoice', 'Owner’s choice')}>
            <Badge tone={org.publicListed ? 'success' : 'neutral'} dot>
              {org.publicListed ? t('school.directory.listed', 'Listed') : t('school.directory.private', 'Private')}
            </Badge>
          </Row>
          <Row label={t('lifecycle.platformBlock', 'Platform')}>
            {org.directoryBlocked ? (
              <Badge tone="danger" dot>
                {t('school.directory.blocked', 'Hidden by the platform')}
              </Badge>
            ) : (
              t('lifecycle.notBlocked', 'Not hidden')
            )}
          </Row>
          {org.directoryBlocked && org.directoryBlockReason && <Row label={t('reason.label', 'Reason')}>{org.directoryBlockReason}</Row>}
        </dl>
        <div className="flex flex-wrap items-center gap-3">
          {org.directoryBlocked ? (
            <Button size="sm" variant="outline" icon={ShieldCheck} loading={busy} onClick={() => run(() => platformConsoleApi.directory(org.id, { blocked: false, featured: false }), t('lifecycle.unblocked', 'The school can appear in the directory again.'))}>
              {t('lifecycle.unblock', 'Allow in directory')}
            </Button>
          ) : (
            <Button size="sm" variant="outline" icon={EyeOff} onClick={() => setDialog('block')}>
              {t('lifecycle.block', 'Hide from directory')}
            </Button>
          )}
          {!org.directoryBlocked && (
            <span className="inline-flex items-center gap-2 text-sm text-slate-700">
              <Star className="h-4 w-4 text-slate-400" aria-hidden="true" />
              {t('lifecycle.featured', 'Featured')}
              <Switch checked={org.directoryFeatured} disabled={busy} onChange={(next) => run(() => platformConsoleApi.directory(org.id, { blocked: false, featured: next }), next ? t('lifecycle.nowFeatured', 'Featured in the directory.') : t('lifecycle.notFeatured', 'No longer featured.'))} label={t('lifecycle.featured', 'Featured')} />
            </span>
          )}
        </div>
      </Card>

      <Card>
        <CardHeader
          title={t('school.owner', 'Owner')}
          action={
            <Button size="sm" variant="outline" icon={UserPlus} onClick={() => setDialog('owner')} disabled={archived}>
              {t('school.addOwnerButton', 'Add an owner')}
            </Button>
          }
        />
        {owner ? (
          <dl>
            <Row label={t('common.name', 'Name')}>{owner.name}</Row>
            <Row label={t('school.email', 'Email')}>
              <span dir="ltr">{owner.email}</span>
            </Row>
            <Row label={t('common.status', 'Status')}>{owner.active ? t('status.active', 'Active') : t('status.inactive', 'Inactive')}</Row>
          </dl>
        ) : (
          <p className="text-sm text-slate-500">{t('school.noOwner', 'No owner information is available.')}</p>
        )}
        <p className="mt-3 text-xs text-slate-500">{t('school.ownerNote', 'Adding an owner never removes the existing one; a school always keeps at least one active owner.')}</p>
      </Card>

      <Card>
        <CardHeader title={t('lifecycle.leaving', 'Offboarding')} description={t('lifecycle.leavingHint', 'The owner asks to leave; the platform confirms (archiving locks everyone out); the data is purged after the retention window.')} />
        <dl className="mb-4">
          <Row label={t('lifecycle.lastExport', 'Data last exported by the owner')}>{lifecycle.lastExportAt ? formatDateTime(lifecycle.lastExportAt) : t('lifecycle.neverExported', 'Never')}</Row>
          <Row label={t('lifecycle.requested', 'Owner asked to leave')}>{lifecycle.offboardRequestedAt ? formatDateTime(lifecycle.offboardRequestedAt) : null}</Row>
          <Row label={t('lifecycle.archived', 'Archived')}>{lifecycle.archivedAt ? formatDateTime(lifecycle.archivedAt) : null}</Row>
          <Row label={t('lifecycle.purgeOn', 'Purged automatically from')}>{lifecycle.purgeEligibleAt ? formatDate(lifecycle.purgeEligibleAt) : null}</Row>
        </dl>
        <div className="flex flex-wrap gap-2">
          {lifecycle.offboardRequestedAt && !lifecycle.archivedAt && (
            <Button size="sm" variant="danger" icon={Flame} onClick={() => setDialog('offboard')}>
              {t('lifecycle.confirmOffboard', 'Confirm offboarding')}
            </Button>
          )}
          {archived && (
            <Button size="sm" variant="danger" icon={Flame} onClick={() => setDialog('purge')}>
              {t('lifecycle.purgeNow', 'Purge now')}
            </Button>
          )}
          {!lifecycle.offboardRequestedAt && !archived && <p className="text-sm text-slate-500">{t('lifecycle.notLeaving', 'No offboarding has been requested.')}</p>}
        </div>
      </Card>

      {lifecycle.signupReview !== 'NONE' && (
        <Card className="lg:col-span-2">
          <CardHeader title={t('lifecycle.signup', 'Signup review')} />
          <dl>
            <Row label={t('common.status', 'Status')}>{{ PENDING: t('signup.awaiting', 'Awaiting review'), APPROVED: t('signup.approved', 'Approved'), REJECTED: t('signup.rejected', 'Rejected') }[lifecycle.signupReview]}</Row>
            <Row label={t('signup.emailVerified', 'Email verified')}>{lifecycle.signupEmailVerifiedAt ? formatDateTime(lifecycle.signupEmailVerifiedAt) : null}</Row>
            <Row label={t('signup.reviewed', 'Reviewed')}>{lifecycle.signupReviewedAt ? formatDateTime(lifecycle.signupReviewedAt) : null}</Row>
            <Row label={t('signup.note', 'Note')}>{lifecycle.signupReviewNote}</Row>
          </dl>
        </Card>
      )}

      <ConfirmDialog
        open={dialog === 'suspend'}
        onClose={close}
        onConfirm={() => { close(); run(() => platformOrganizationApi.updateStatus(org.id, 'SUSPENDED'), t('schools.suspendedDone', '{name} is suspended.', { name: org.name })); }}
        title={t('schools.suspendTitle', 'Suspend this school?')}
        message={t('schools.suspendMessage', 'Nobody at {name} will be able to sign in until it is reactivated. Their data is not touched.', { name: org.name })}
        confirmLabel={t('schools.suspend', 'Suspend')}
      />
      <ConfirmDialog
        open={dialog === 'reactivate'}
        onClose={close}
        onConfirm={() => { close(); run(() => platformOrganizationApi.updateStatus(org.id, 'ACTIVE'), t('schools.reactivated', '{name} is active again.', { name: org.name })); }}
        tone="primary"
        title={t('schools.reactivateTitle', 'Reactivate this school?')}
        message={t('schools.reactivateMessage', 'Everyone at {name} can sign in again.', { name: org.name })}
        confirmLabel={t('schools.reactivate', 'Reactivate')}
      />
      <ConfirmDialog
        open={dialog === 'offboard'}
        onClose={close}
        onConfirm={() => { close(); run(() => platformOrganizationApi.confirmOffboard(org.id), t('lifecycle.offboardConfirmed', 'The school is archived and locked out.')); }}
        title={t('lifecycle.confirmOffboardTitle', 'Confirm offboarding?')}
        message={t('lifecycle.confirmOffboardMessage', '{name} is archived and every sign-in stops immediately. Its data is kept until the retention window ends, then purged.', { name: org.name })}
        confirmLabel={t('lifecycle.confirmOffboard', 'Confirm offboarding')}
      />
      <ReasonDialog
        open={dialog === 'block'}
        onClose={close}
        title={t('lifecycle.block', 'Hide from directory')}
        message={t('lifecycle.blockMessage', 'The school disappears from the public directory and its public page. The owner’s own choice is not changed.')}
        confirmLabel={t('lifecycle.block', 'Hide from directory')}
        onSubmit={async (reason) => {
          await platformConsoleApi.directory(org.id, { blocked: true, reason, featured: false });
          toast.success(t('lifecycle.blocked', 'The school is hidden from the directory.'));
          onChanged();
        }}
      />

      <Modal
        open={dialog === 'purge'}
        onClose={busy ? undefined : close}
        size="sm"
        title={t('lifecycle.purgeTitle', 'Purge this school permanently?')}
        description={t('lifecycle.purgeMessage', 'Every record of {name} is deleted from every service. This cannot be undone.', { name: org.name })}
        footer={
          <>
            <Button variant="outline" onClick={close} disabled={busy}>{t('common.cancel', 'Cancel')}</Button>
            <Button variant="danger" loading={busy} disabled={purgeText !== org.slug} onClick={async () => { const ok = await run(() => platformOrganizationApi.purge(org.id), t('lifecycle.purged', 'The school was purged.'), { reload: false }); if (ok) { close(); navigate('/app/schools'); } }}>
              {t('lifecycle.purgeNow', 'Purge now')}
            </Button>
          </>
        }
      >
        <Input label={t('lifecycle.typeSlug', 'Type “{slug}” to confirm', { slug: org.slug })} dir="ltr" value={purgeText} onChange={(event) => setPurgeText(event.target.value)} autoComplete="off" />
      </Modal>

      <Modal
        open={dialog === 'owner'}
        onClose={busy ? undefined : close}
        size="md"
        title={t('school.addOwnerButton', 'Add an owner')}
        footer={
          <>
            <Button variant="outline" onClick={close} disabled={busy}>{t('common.cancel', 'Cancel')}</Button>
            <Button onClick={submitOwner} loading={busy}>{t('school.addOwner', 'Add owner')}</Button>
          </>
        }
      >
        <div className="space-y-4">
          {ownerError && <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">{ownerError}</p>}
          <Input label={t('school.ownerName', 'Owner’s full name')} required value={ownerForm.name} onChange={(event) => setOwnerForm({ ...ownerForm, name: event.target.value })} />
          <Input label={t('school.ownerEmail', 'Owner’s email')} type="email" dir="ltr" required value={ownerForm.email} onChange={(event) => setOwnerForm({ ...ownerForm, email: event.target.value })} />
          <Input label={t('school.ownerPassword', 'Temporary password')} type="password" required autoComplete="new-password" hint={t('school.ownerPasswordHint', 'At least 8 characters. The owner can change it after signing in.')} value={ownerForm.password} onChange={(event) => setOwnerForm({ ...ownerForm, password: event.target.value })} />
        </div>
      </Modal>
    </div>
  );
}
