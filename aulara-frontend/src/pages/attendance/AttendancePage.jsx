import { useMemo, useRef, useState } from 'react';
import { Check, CheckCheck, ChevronLeft, Clock, Lock, Pencil, Send, X } from 'lucide-react';
import { sessionApi } from '@/api/sessionApi';
import { attendanceApi } from '@/api/attendanceApi';
import { courseApi } from '@/api/courseApi';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Input, Select, Textarea } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { PersonCell } from '@/components/ui/PersonCell';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useGroupNames } from '@/hooks/useGroups';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { ROLES } from '@/utils/constants';
import { SESSION_STATUS_TONE, sessionStatusLabels } from '@/utils/labels';
import { todayISO } from '@/utils/dates';
import { cn } from '@/utils/cn';
import { hasCapability, isAdminLevel } from '@/utils/permissions';

const STATUSES = ['PRESENT', 'ABSENT', 'LATE'];
const STATUS_META = {
  PRESENT: { icon: Check, active: 'bg-success-50 text-success-800 ring-success-500 dark:bg-success-500/10 dark:text-success-200' },
  ABSENT: { icon: X, active: 'bg-danger-50 text-danger-800 ring-danger-500 dark:bg-danger-500/10 dark:text-danger-200' },
  LATE: { icon: Clock, active: 'bg-warning-50 text-warning-800 ring-warning-500 dark:bg-warning-500/10 dark:text-warning-200' },
};
const statusLabels = (t) => ({
  PRESENT: t('status.present', 'Present'),
  ABSENT: t('status.absent', 'Absent'),
  LATE: t('status.late', 'Late'),
});

/**
 * Real attendance, per session (session-service). Viewing/marking a session is the owning teacher, an
 * owner/administrator, or a branch-manager/staff who holds MARK_ATTENDANCE (the RECEPTION and BRANCH_LEAD presets
 * carry it; FINANCE does not) — the server is the authority on this, the frontend only avoids inviting a click that
 * would 403. A student/parent account never reaches this page (its route is admin + teacher only).
 */
export default function AttendancePage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isAdmin = user.role === ROLES.SCHOOL_ADMIN;
  const isOwnerOrAdmin = isAdminLevel(user);
  const canOpenSessions = user.apiRole === 'TEACHER' || hasCapability(user, 'MARK_ATTENDANCE');

  const [date, setDate] = useState(todayISO());
  const [sessionId, setSessionId] = useState(null);

  const sessionsState = useAsync(
    (signal) => {
      const today = todayISO();
      if (date < today) return sessionApi.list({ scope: 'past', signal });
      if (date > today) return sessionApi.list({ scope: 'upcoming', signal });
      return sessionApi.list({ scope: 'today', signal });
    },
    [date],
  );
  const daySessions = (sessionsState.data ?? []).filter((s) => s.startTime.slice(0, 10) === date).sort((a, b) => a.startTime.localeCompare(b.startTime));

  const courseIds = useMemo(() => [...new Set(daySessions.map((s) => s.courseId))], [daySessions]);
  const coursesState = useAsync(
    async (signal) => {
      const entries = await Promise.all(courseIds.map((id) => courseApi.get(id, { signal }).catch(() => null)));
      return new Map(courseIds.map((id, index) => [id, entries[index]]));
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [courseIds.join(',')],
  );

  const groupNames = useGroupNames(daySessions);
  const sessionTitle = (s) => {
    const course = coursesState.data?.get(s.courseId)?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: s.courseId });
    const group = groupNames.get(s.groupId)?.name;
    return group ? `${course} · ${group}` : course;
  };

  if (!canOpenSessions) {
    return (
      <>
        <PageHeader title={t('attendance.title', 'Attendance')} />
        <Card>
          <EmptyState icon={Lock} title={t('attendance.noAccess', 'Not available to your account')} description={t('attendance.noAccessHint', 'Taking attendance needs the "Mark attendance" capability.')} />
        </Card>
      </>
    );
  }

  const session = sessionId ? daySessions.find((s) => s.id === sessionId) : null;

  return (
    <>
      <PageHeader
        title={t('attendance.title', 'Attendance')}
        description={isAdmin ? t('attendance.adminHint', "The school's scheduled sessions.") : t('attendance.teacherHint', 'Your scheduled sessions.')}
      />

      {session ? (
        <SessionAttendance
          session={session}
          title={sessionTitle(session)}
          onBack={() => setSessionId(null)}
        />
      ) : (
        <>
          <div className="mb-4 max-w-xs">
            <Input type="date" label={t('common.date', 'Date')} value={date} onChange={(event) => event.target.value && setDate(event.target.value)} />
          </div>
          {sessionsState.error ? (
            <ErrorState error={sessionsState.error} onRetry={sessionsState.reload} />
          ) : sessionsState.loading && sessionsState.data === null ? (
            <div className="space-y-3" aria-busy="true">
              {Array.from({ length: 3 }, (_, index) => (
                <Skeleton key={index} className="h-16 w-full" />
              ))}
            </div>
          ) : daySessions.length === 0 ? (
            <Card>
              <EmptyState title={t('attendance.noSessions', 'No sessions this day')} />
            </Card>
          ) : (
            <ul className="space-y-2">
              {daySessions.map((s) => (
                <li key={s.id}>
                  <button
                    type="button"
                    onClick={() => setSessionId(s.id)}
                    className="flex w-full flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-surface px-4 py-3 text-start transition hover:border-primary-300 hover:shadow-soft dark:border-slate-700"
                  >
                    <div className="min-w-0">
                      <p className="font-medium text-slate-900" dir="ltr">
                        {formatTime(s.startTime)} – {formatTime(s.endTime)}
                      </p>
                      <p className="truncate text-sm text-slate-600">{sessionTitle(s)}</p>
                    </div>
                    <Badge tone={SESSION_STATUS_TONE[s.status] ?? 'neutral'} dot>
                      {sessionStatusLabel(t, s.status)}
                    </Badge>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </>
  );
}

function sessionStatusLabel(t, status) {
  return sessionStatusLabels(t)[status] ?? status;
}

function formatTime(iso) {
  return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

/** "Student 12 has no active subscription; attendance blocked" (403, only when the server's strict mode is on) — the id of the student the server named. */
const noPlanStudentId = (error) => (error?.status === 403 ? Number(/Student (\d+) has no active subscription/.exec(error.detail ?? '')?.[1]) || null : null);
/** "Student 12 is not enrolled in this session's group" (400) — the id of the student the server named. */
const notOnRosterStudentId = (error) => (error?.status === 400 ? Number(/Student (\d+) is not enrolled/.exec(error.detail ?? '')?.[1]) || null : null);

function SessionAttendance({ session, title, onBack }) {
  const { t } = useI18n();
  const { user } = useAuth();
  const toast = useToast();
  const [correcting, setCorrecting] = useState(null); // an attendance entry, or null
  const [draft, setDraft] = useState(null); // studentId -> the status the teacher picked (not yet saved)
  const [submitting, setSubmitting] = useState(false);
  const [confirmingSubmit, setConfirmingSubmit] = useState(false);
  const [failure, setFailure] = useState(null);
  const [noPlan, setNoPlan] = useState(() => new Set()); // students the server refused for having no live plan
  // One key per finalize attempt: the confirm dialog makes it, and a retry of the same attempt reuses it (the server answers a replay with the first outcome).
  const submitKey = useRef(null);

  const attendance = useAsync(
    async (signal) => {
      const view = await attendanceApi.view(session.id, { signal });
      // What the teacher already picked stays; a student with a saved mark and no pick shows the saved mark; a student nobody has marked stays unmarked.
      setDraft((previous) => Object.fromEntries(view.entries.map((entry) => [entry.studentId, previous?.[entry.studentId] ?? entry.status ?? null])));
      return view;
    },
    [session.id],
  );

  // The session's status can change under us (finalizing completes it) — once the view has loaded, its own
  // `sessionStatus` is the live truth; the `session` prop (from the day's list) is only a pre-fetch fallback.
  const liveStatus = attendance.data?.sessionStatus ?? session.status;
  // Whether the session has started is the school's clock, not this browser's: the server refuses an early mark with its own message, shown as it comes.
  const canEdit = liveStatus === 'PLANNED';
  const notStartedYet = liveStatus === 'PLANNED' && new Date(session.startTime) > new Date();
  // A finalized mark can be corrected by owners, administrators and front desk (STAFF) — a branch manager is refused by the
  // server even though they can record attendance — and only inside the server's correction window, which it enforces.
  const canCorrect = liveStatus === 'COMPLETED' && ['OWNER', 'ORG_ADMIN', 'STAFF'].includes(user.apiRole);

  const entries = attendance.data?.entries ?? [];
  // Only the marks the teacher changed are sent: the server upserts them and every other mark stays as it is.
  const pending = entries.filter((entry) => draft?.[entry.studentId] && draft[entry.studentId] !== entry.status && !noPlan.has(entry.studentId));
  const unmarkedAfter = entries.filter((entry) => !(draft?.[entry.studentId] && !noPlan.has(entry.studentId)) && !entry.status).length;

  const nameOf = (studentId) => entries.find((entry) => entry.studentId === studentId)?.name ?? t('attendance.studentNumber', 'Student #{id}', { id: studentId });

  /** Sends the pending marks. A student the server refuses for having no live plan is left out and the rest are sent again, so nobody else's mark is lost. */
  const writeMarks = async () => {
    let remaining = pending;
    const skipped = [];
    while (remaining.length > 0) {
      try {
        await attendanceApi.mark(session.id, { marks: remaining.map((entry) => ({ studentId: entry.studentId, status: draft[entry.studentId] })) });
        break;
      } catch (error) {
        const blockedId = noPlanStudentId(error);
        const hit = blockedId && remaining.find((entry) => entry.studentId === blockedId);
        if (!hit) throw error;
        skipped.push(hit);
        remaining = remaining.filter((entry) => entry !== hit);
      }
    }
    if (skipped.length) {
      setNoPlan((previous) => new Set([...previous, ...skipped.map((entry) => entry.studentId)]));
      setDraft((previous) => ({ ...previous, ...Object.fromEntries(skipped.map((entry) => [entry.studentId, null])) }));
      toast.warning(t('attendance.noPlanSkipped', '{names} has no active plan, so was not marked.', { names: skipped.map((entry) => entry.name).join(', ') }));
    }
    return remaining.length;
  };

  /** Shows a refused request as the server worded it; a request refused because the session or the roster changed also refreshes the screen (the picks stay). */
  const explain = (error) => {
    const rosterId = notOnRosterStudentId(error);
    setFailure(rosterId ? t('attendance.notOnRoster', '{name} is no longer enrolled in this group. The list is refreshed; your other marks are kept.', { name: nameOf(rosterId) }) : error.message);
    if (rosterId || error.isConflict || error.isWriteRejected) attendance.reload();
  };

  const save = async () => {
    if (!attendance.data || pending.length === 0) return;
    setSubmitting(true);
    setFailure(null);
    try {
      const sent = await writeMarks();
      if (sent > 0) toast.success(t('attendance.saved', 'Attendance saved.'));
      attendance.reload();
    } catch (error) {
      explain(error);
    } finally {
      setSubmitting(false);
    }
  };

  const askFinalize = () => {
    submitKey.current = crypto.randomUUID();
    setConfirmingSubmit(true);
  };

  const finalize = async () => {
    setConfirmingSubmit(false);
    setSubmitting(true);
    setFailure(null);
    try {
      await writeMarks();
      await attendanceApi.submit(session.id, { idempotencyKey: submitKey.current ?? undefined });
      submitKey.current = null;
      toast.success(t('attendance.submitted', 'Attendance finalized. The session is now completed.'));
      attendance.reload();
    } catch (error) {
      explain(error);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="space-y-4">
      <Button variant="ghost" size="sm" icon={ChevronLeft} onClick={onBack}>
        {t('attendance.backToSessions', 'Back to sessions')}
      </Button>

      <Card>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 className="text-lg font-semibold text-slate-900">{title}</h2>
            <p className="text-sm text-slate-500" dir="ltr">
              {formatTime(session.startTime)} – {formatTime(session.endTime)}
            </p>
          </div>
          <Badge tone={SESSION_STATUS_TONE[liveStatus] ?? 'neutral'} dot>
            {sessionStatusLabel(t, liveStatus)}
          </Badge>
        </div>
        {notStartedYet && <p className="mt-3 text-sm text-warning-700 dark:text-warning-300">{t('attendance.notStarted', "This session hasn't started yet — attendance can be recorded once it does.")}</p>}
      </Card>

      {failure && (
        <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
          {failure}
        </p>
      )}

      {attendance.error ? (
        <ErrorState error={attendance.error} onRetry={attendance.reload} />
      ) : attendance.loading && attendance.data === null ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 4 }, (_, index) => (
            <Skeleton key={index} className="h-14 w-full" />
          ))}
        </div>
      ) : attendance.data.entries.length === 0 ? (
        <Card>
          <EmptyState title={t('attendance.noStudents', 'No students enrolled in this group')} />
        </Card>
      ) : (
        <Card padded={false}>
          <div className="flex flex-col gap-3 border-b border-slate-100 p-4 sm:flex-row sm:items-center sm:justify-between">
            <p className="text-sm text-slate-600">{t('attendance.progress', '{marked}/{total} marked', { marked: attendance.data.markedCount, total: attendance.data.totalStudents })}</p>
            {canEdit && (
              <Button
                variant="outline"
                size="sm"
                icon={CheckCheck}
                onClick={() => setDraft(Object.fromEntries(attendance.data.entries.map((entry) => [entry.studentId, noPlan.has(entry.studentId) ? null : 'PRESENT'])))}
              >
                {t('attendance.allPresent', 'Mark all present')}
              </Button>
            )}
          </div>
          <ul className="divide-y divide-slate-100">
            {attendance.data.entries.map((entry) => (
              <li key={entry.studentId} className="flex flex-col gap-3 px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
                <PersonCell name={entry.name} size="sm" />
                {canEdit ? (
                  <div className="flex flex-wrap items-center gap-2">
                    {noPlan.has(entry.studentId) && (
                      <Badge tone="warning" dot>
                        {t('attendance.noPlan', 'No active plan')}
                      </Badge>
                    )}
                    <StatusToggle value={draft?.[entry.studentId]} onChange={(status) => setDraft((d) => ({ ...d, [entry.studentId]: status }))} name={entry.name} />
                  </div>
                ) : (
                  <div className="flex items-center gap-2">
                    <Badge tone={{ PRESENT: 'success', ABSENT: 'danger', LATE: 'warning' }[entry.status] ?? 'neutral'} dot>
                      {entry.status ? statusLabels(t)[entry.status] : t('attendance.unmarked', 'Not marked')}
                    </Badge>
                    {canCorrect && entry.status && (
                      <Button size="sm" variant="ghost" icon={Pencil} onClick={() => setCorrecting(entry)}>
                        {t('attendance.correct', 'Correct')}
                      </Button>
                    )}
                  </div>
                )}
              </li>
            ))}
          </ul>
          {canEdit && (
            <div className="sticky bottom-0 flex flex-wrap items-center justify-end gap-3 rounded-b-xl border-t border-slate-100 bg-surface/95 p-4 backdrop-blur">
              <Button variant="outline" loading={submitting} disabled={pending.length === 0} onClick={save}>
                {t('attendance.save', 'Save')}
              </Button>
              <Button icon={Send} loading={submitting} onClick={askFinalize}>
                {t('attendance.finalize', 'Finalize')}
              </Button>
            </div>
          )}
        </Card>
      )}

      {canCorrect && (
        <CorrectionModal
          key={correcting?.studentId ?? 'none'}
          open={Boolean(correcting)}
          sessionId={session.id}
          entry={correcting}
          onClose={() => setCorrecting(null)}
          onSaved={() => {
            setCorrecting(null);
            attendance.reload();
            toast.success(t('attendance.corrected', 'Attendance corrected.'));
          }}
        />
      )}

      <ConfirmDialog
        open={confirmingSubmit}
        onClose={() => setConfirmingSubmit(false)}
        onConfirm={finalize}
        tone="primary"
        title={t('attendance.finalizeTitle', 'Finalize this session?')}
        message={
          unmarkedAfter > 0
            ? t('attendance.finalizePartial', '{count} of {total} students are not marked and will have no attendance record. The session becomes completed and its attendance can no longer be edited here.', { count: unmarkedAfter, total: attendance.data?.totalStudents ?? 0 })
            : t('attendance.finalizeMessage', 'The session becomes completed and its attendance can no longer be edited here.')
        }
        confirmLabel={t('attendance.finalize', 'Finalize')}
      />
    </div>
  );
}

function StatusToggle({ value, onChange, name }) {
  const { t } = useI18n();
  const labels = statusLabels(t);
  return (
    <div role="radiogroup" aria-label={name} className="inline-flex flex-wrap gap-1.5">
      {STATUSES.map((status) => {
        const { icon: Icon, active } = STATUS_META[status];
        const selected = value === status;
        return (
          <button
            key={status}
            type="button"
            role="radio"
            aria-checked={selected}
            onClick={() => onChange(status)}
            className={cn(
              'inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-medium ring-1 ring-inset transition focus-visible:ring-2',
              selected ? cn(active, 'ring-2') : 'text-slate-500 ring-slate-200 hover:bg-slate-50 hover:text-slate-800',
            )}
          >
            <Icon className="h-3.5 w-3.5" aria-hidden="true" />
            {labels[status]}
          </button>
        );
      })}
    </div>
  );
}

/**
 * Corrects one finalized mark. The original is kept and the correction appended, with who did it and why — so a reason is
 * required. The server refuses it once the correction window has passed and says so; that message is shown as it comes.
 */
function CorrectionModal({ open, sessionId, entry, onClose, onSaved }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const required = t('form.required', 'This field is required');
  const labels = statusLabels(t);
  const options = STATUSES.filter((status) => status !== entry?.status);
  const form = useForm({ newStatus: options[0] ?? '', reason: '' }, (v) => ({
    newStatus: v.newStatus ? '' : required,
    reason: v.reason.trim() ? '' : required,
  }));
  // The client's operation id for this correction: a retry of the same dialog sends the same one, so the server never applies it twice.
  const correctionId = useRef(crypto.randomUUID());
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await attendanceApi.correct(sessionId, { studentId: entry.studentId, newStatus: v.newStatus, reason: v.reason.trim(), correctionId: correctionId.current });
      onSaved();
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
      title={t('attendance.correctTitle', 'Correct attendance')}
      description={entry ? t('attendance.correctHint', '{name} is recorded as {status}. The original mark is kept; your correction is added with your name and reason.', { name: entry.name, status: labels[entry.status] }) : undefined}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="correct-attendance-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="correct-attendance-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Select label={t('attendance.newStatus', 'Change to')} required {...form.bind('newStatus')} error={form.errors.newStatus} options={options.map((status) => ({ value: status, label: labels[status] }))} />
        <Textarea label={t('attendance.reason', 'Reason')} required rows={3} maxLength={500} {...form.bind('reason')} error={form.errors.reason} />
      </form>
    </Modal>
  );
}
