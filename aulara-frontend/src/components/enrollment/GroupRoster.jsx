import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Search, UserPlus, X } from 'lucide-react';
import { enrollmentApi } from '@/api/enrollmentApi';
import { toLocalDateTime } from '@/api/types';
import { groupApi } from '@/api/groupApi';
import { userAdminApi } from '@/api/userAdminApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Avatar } from '@/components/ui/Avatar';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { isAdminLevel } from '@/utils/permissions';
import { upgradeMessage } from '@/utils/upgrade';

const ENTITLEMENT_TONE = { ACTIVE: 'success', EXPIRING_SOON: 'warning', EXPIRED: 'danger', NONE: 'neutral' };

/**
 * Who is enrolled in a group, and enrolling and withdrawing students (`GET /api/groups/{groupId}/roster`, `POST …/enrollments`, `DELETE …/enrollments/{studentId}`).
 * Reading the roster is for owners, administrators and the group's own teacher (the server refuses a branch manager or front desk, so with `canRead` false
 * the list is not asked for and only the name search is offered); enrolling and withdrawing need MANAGE_ENROLLMENTS (`canManage`). Each row carries the student's plan badge for the group's course. A student
 * just enrolled is added to the list with a `updatedAfter` read (only the rows changed since the newest one on screen); a withdrawal reloads the whole roster.
 * `bare` drops the card around the list, for use inside a dialog.
 */
export function GroupRoster({ groupId, canManage, canRead = true, onChanged, bare = false }) {
  const { t, formatDate } = useI18n();
  const toast = useToast();
  const group = useAsync((signal) => groupApi.get(groupId, { signal }), [groupId]);
  const roster = useAsync((signal) => (canRead ? enrollmentApi.roster(groupId, { signal }) : Promise.resolve([])), [groupId, canRead]);
  const [added, setAdded] = useState([]);
  const [adding, setAdding] = useState(false);
  const [withdrawing, setWithdrawing] = useState(null);

  useEffect(() => setAdded([]), [roster.data]);
  const rows = useMemo(() => {
    if (!roster.data) return null;
    const known = new Set(roster.data.map((entry) => entry.studentId));
    return [...roster.data, ...added.filter((entry) => !known.has(entry.studentId))];
  }, [roster.data, added]);

  // The group itself (`GET /api/groups/{id}`) gives the places taken, whether it is full and whether it is archived, fresh after every change.
  const archived = group.data?.status === 'ARCHIVED';
  const full = group.data ? group.data.enrolledCount >= group.data.capacity : false;
  const reload = () => {
    roster.reload();
    group.reload();
    onChanged?.();
  };

  // Only what changed since the newest enrolment on screen; if that read fails, the whole roster is read again.
  const afterEnrol = async () => {
    setAdding(false);
    group.reload();
    onChanged?.();
    const newest = (rows ?? []).map((entry) => entry.enrolledAt).filter(Boolean).sort().at(-1);
    // The stamp is marked UTC for display; the server reads `updatedAfter` as UTC without the Z.
    const checkpoint = newest ? toLocalDateTime(newest) : undefined;
    try {
      const changed = await enrollmentApi.roster(groupId, { updatedAfter: checkpoint });
      setAdded((previous) => [...previous, ...changed]);
    } catch {
      roster.reload();
    }
    toast.success(t('classes.studentAdded', 'Student enrolled in this group.'));
  };

  const addButton = canManage && !archived && (
    <Button size="sm" icon={UserPlus} onClick={() => setAdding(true)} disabled={full}>
      {t('classes.addStudent', 'Add student')}
    </Button>
  );

  const body = (
    <>
      {group.data && <p className="mb-3 text-sm text-slate-500">{t('courses.seats', '{enrolled} of {capacity} places taken.', { enrolled: group.data.enrolledCount, capacity: group.data.capacity })}</p>}
      {full && !archived && <p className="mb-3 text-xs text-warning-700 dark:text-warning-300">{t('classes.groupFull', 'This group is at capacity.')}</p>}
      {!canRead ? (
        <p className="text-sm text-slate-500">{t('courses.rosterAdminOnly', 'Only owners, administrators and the group’s teacher can see who is enrolled; you can add a student by name above.')}</p>
      ) : (
      <AsyncView state={{ ...roster, data: rows }} rows={3}>
        {(list) =>
          list.length === 0 ? (
            <EmptyState title={t('classes.noStudents', 'No students yet')} description={canManage && !archived ? t('classes.noStudentsHint', 'Add the first student to this group.') : undefined} />
          ) : (
            <ul className="divide-y divide-slate-100">
              {list.map((student) => (
                <li key={student.studentId} className="flex items-center justify-between gap-3 py-3">
                  <div className="flex min-w-0 items-center gap-3">
                    <Avatar name={student.name} size="sm" />
                    <div className="min-w-0">
                      <p className="truncate font-medium text-slate-900">{student.name}</p>
                      <p className="text-xs text-slate-500">{t('classes.enrolledOn', 'Enrolled {date}', { date: formatDate(student.enrolledAt) })}</p>
                    </div>
                  </div>
                  <div className="flex shrink-0 items-center gap-2">
                    {student.entitlement && student.entitlement !== 'UNKNOWN' && (
                      <Badge tone={ENTITLEMENT_TONE[student.entitlement] ?? 'neutral'} dot>
                        {{ ACTIVE: t('plan.statusActive', 'Active'), EXPIRING_SOON: t('plan.statusExpiring', 'Ends soon'), EXPIRED: t('plan.statusExpired', 'Expired'), NONE: t('courses.noPlan', 'No plan') }[student.entitlement]}
                      </Badge>
                    )}
                    {canManage && !archived && (
                      <Button size="sm" variant="ghost" icon={X} className="text-danger-600 hover:bg-danger-50 dark:text-danger-300" onClick={() => setWithdrawing(student)}>
                        {t('classes.withdraw', 'Withdraw')}
                      </Button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )
        }
      </AsyncView>
      )}
      {canManage && <AddStudentModal open={adding} groupId={groupId} alreadyEnrolled={rows ?? []} onClose={() => setAdding(false)} onAdded={afterEnrol} />}
      <ConfirmDialog
        open={Boolean(withdrawing)}
        onClose={() => setWithdrawing(null)}
        tone="danger"
        title={t('classes.withdrawTitle', 'Withdraw {name}?', { name: withdrawing?.name })}
        message={t('classes.withdrawMessage', 'They leave this group. Attendance already recorded stays.')}
        confirmLabel={t('classes.withdraw', 'Withdraw')}
        onConfirm={async () => {
          const s = withdrawing;
          setWithdrawing(null);
          try {
            await enrollmentApi.withdraw(groupId, s.studentId);
            reload();
            toast.success(t('classes.withdrawn', '{name} was withdrawn.', { name: s.name }));
          } catch (error) {
            toast.error(t('classes.actionFailed', 'That could not be done.'), error.message);
          }
        }}
      />
    </>
  );

  if (bare) {
    return (
      <div>
        {addButton && <div className="mb-4 flex justify-end">{addButton}</div>}
        {body}
      </div>
    );
  }
  return (
    <Card>
      <CardHeader title={t('classes.rosterTab', 'Roster')} action={addButton} />
      {body}
    </Card>
  );
}

/**
 * Finds students through the real People search (`/api/users?role=STUDENT`) — owners, administrators, branch managers and front desk may list students; the
 * server refuses anyone else (a teacher holding MANAGE_ENROLLMENTS), which shows the "not available" state instead of a false "no match". Picking a student
 * enrols them (`POST /api/groups/{groupId}/enrollments`): a full, archived or already-enrolled group answers 409 and a plan with no room left answers 422
 * `upgrade_required`; both are shown as the server words them, the second with a link to the plan.
 */
function AddStudentModal({ open, groupId, alreadyEnrolled, onClose, onAdded }) {
  const { t } = useI18n();
  const { user } = useAuth();
  const [q, setQ] = useState('');
  const [results, setResults] = useState(null);
  const [searchError, setSearchError] = useState(null);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);

  useEffect(() => {
    setSearchError(null);
    if (!open || q.trim().length < 2) {
      setResults(null);
      return undefined;
    }
    const controller = new AbortController();
    const timer = setTimeout(async () => {
      try {
        const page = await userAdminApi.search({ role: 'STUDENT', status: 'ACTIVE', q: q.trim(), size: 8 }, { signal: controller.signal });
        setResults(page.content);
      } catch (error) {
        if (error?.name === 'AbortError') return;
        setSearchError(error);
        setResults([]);
      }
    }, 250);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [q, open]);

  const enrolledIds = new Set(alreadyEnrolled.map((student) => student.studentId));
  const visibleResults = results?.filter((student) => !enrolledIds.has(student.id)) ?? results;

  const pick = async (student) => {
    setBusy(true);
    setFailure(null);
    try {
      await enrollmentApi.enroll(groupId, { studentId: student.id });
      setQ('');
      onAdded();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  };

  const upgrade = upgradeMessage(t, failure);

  return (
    <Modal
      open={open}
      onClose={() => !busy && onClose()}
      title={t('classes.addStudent', 'Add student')}
      description={t('classes.addStudentHint', 'Only adult learners appear here directly; minors are enrolled the same way, found by name.')}
    >
      {failure && (
        <p role="alert" className="mb-4 rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
          {upgrade ?? failure.message}
          {upgrade && isAdminLevel(user) && (
            <>
              {' '}
              <Link to="/app/billing" className="font-semibold underline">
                {t('plan.seePlan', 'See your plan')}
              </Link>
            </>
          )}
        </p>
      )}
      <div className="relative mb-3">
        <Search className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
        <input
          type="search"
          autoFocus
          value={q}
          onChange={(e) => setQ(e.target.value)}
          placeholder={t('classes.findStudent', 'Find a student by name…')}
          className="block w-full rounded-lg border border-slate-300 bg-surface py-2.5 pe-3.5 ps-10 text-sm text-slate-900 shadow-sm placeholder:text-slate-500 focus:border-primary-500 focus:outline-none focus:ring-2 focus:ring-primary-500/30 disabled:opacity-60"
        />
      </div>
      {q.trim().length >= 2 &&
        (searchError ? (
          <ErrorState error={searchError} className="py-6" />
        ) : (
          <ul className="max-h-72 space-y-1 overflow-y-auto">
            {visibleResults === null ? (
              <li className="px-2 py-3 text-sm text-slate-500">{t('common.loading', 'Loading')}…</li>
            ) : visibleResults.length === 0 ? (
              <li className="px-2 py-3 text-sm text-slate-500">{t('classes.noStudentResults', 'No matching student.')}</li>
            ) : (
              visibleResults.map((student) => (
                <li key={student.id}>
                  <button type="button" disabled={busy} onClick={() => pick(student)} className="flex w-full items-center gap-3 rounded-lg px-3 py-2 text-start text-sm hover:bg-slate-50 disabled:opacity-50">
                    <Avatar name={student.name} size="sm" />
                    <span className="min-w-0">
                      <span className="block truncate font-medium text-slate-900">{student.name}</span>
                      <span className="block truncate text-xs text-slate-500" dir="ltr">{student.email || t('users.noLogin', 'No login — reached through a parent')}</span>
                    </span>
                  </button>
                </li>
              ))
            )}
          </ul>
        ))}
    </Modal>
  );
}
