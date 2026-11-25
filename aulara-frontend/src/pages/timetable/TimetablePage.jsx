import { useMemo, useState } from 'react';
import { Ban, CalendarClock, CalendarDays, Clock, MessageSquarePlus, Plus, RefreshCw, Repeat, RotateCcw, UserRound } from 'lucide-react';
import { sessionApi } from '@/api/sessionApi';
import { generationApi } from '@/api/generationApi';
import { roomApi } from '@/api/roomApi';
import { courseApi } from '@/api/courseApi';
import { userAdminApi } from '@/api/userAdminApi';
import { AvailabilityModal } from '@/components/timetable/AvailabilityModal';
import { FamilySchedule } from '@/components/timetable/FamilySchedule';
import { RequestChangeModal } from '@/components/timetable/RequestChangeModal';
import { ScheduleFailure } from '@/components/timetable/ScheduleFailure';
import { TemplatesTab } from '@/components/timetable/TemplatesTab';
import { calendarRange, CalendarToolbar, SessionCalendar, useSessionsBetween } from '@/components/timetable/calendar';
import { Tabs } from '@/components/ui/Tabs';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { ErrorState } from '@/components/ui/ErrorState';
import { Input, Select } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useGroupNames, useGroups } from '@/hooks/useGroups';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { SESSION_STATUS_TONE, sessionStatusLabels } from '@/utils/labels';
import { ROLES } from '@/utils/constants';
import { addDays, mondayOf, todayISO } from '@/utils/dates';
import { hasCapability, isAdminLevel } from '@/utils/permissions';

/**
 * The real weekly schedule, from session-service's actual dated sessions (not a recurring day/period grid — the
 * backend generates real occurrences from schedule templates, per docs/SCHEDULING.md). Reads are scoped server-side: an
 * owner/administrator/branch-manager/staff sees the whole school, a teacher only their own sessions, and a student or
 * parent the sessions of their own (or their children's) courses — the latter two get the read-only `FamilySchedule`.
 */
export default function TimetablePage({ view: forcedView } = {}) {
  const { t, formatDate } = useI18n();
  const { user } = useAuth();
  const isAdmin = user.role === ROLES.SCHOOL_ADMIN;
  const isTeacher = user.role === ROLES.TEACHER;
  const isFamily = !isAdmin && !isTeacher;
  const isOwnerOrAdmin = isAdminLevel(user);
  // A teacher holding the capability gets the same controls as the desk roles; the server decides what each call may touch.
  const canManage = !isFamily && hasCapability(user, 'MANAGE_SESSIONS');
  const canManageTemplates = !isFamily && hasCapability(user, 'MANAGE_SCHEDULE_TEMPLATES');
  const showTemplates = isAdmin || canManageTemplates;

  // `view` is chosen by the Schedule page's own tabs for the staff roles; a teacher or family member only ever sees the calendar.
  const [viewState, setView] = useState('week'); // 'week' (the calendar) | 'templates'
  const view = forcedView ?? viewState;
  const [calendarMode, setCalendarMode] = useState('month'); // 'month' | 'week'
  const [anchor, setAnchor] = useState(todayISO());
  const [teacherFilter, setTeacherFilter] = useState('');
  const [selected, setSelected] = useState(null); // the session whose details are open
  const { from, to } = calendarRange(calendarMode, anchor);
  const sessionsState = useSessionsBetween(from, to, !isFamily);
  const weekSessions = useMemo(() => sessionsState.data ?? [], [sessionsState.data]);

  const courseIds = useMemo(() => [...new Set(weekSessions.map((s) => s.courseId))], [weekSessions]);
  const coursesState = useAsync(
    async (signal) => {
      const entries = await Promise.all(courseIds.map((id) => courseApi.get(id, { signal }).catch(() => null)));
      return new Map(courseIds.map((id, index) => [id, entries[index]]));
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [courseIds.join(',')],
  );

  const groupNames = useGroupNames(weekSessions);

  // Only an owner/administrator may list teachers (the server refuses TEACHER searches from branch managers and
  // front desk), so for everyone else the teacher column and filter simply stay out.
  const teachersState = useAsync(
    (signal) => (isOwnerOrAdmin ? userAdminApi.search({ role: 'TEACHER', status: 'ACTIVE', size: 200, sort: 'name,asc' }, { signal }) : Promise.resolve(null)),
    [isOwnerOrAdmin],
  );
  const teachersById = useMemo(() => new Map((teachersState.data?.content ?? []).map((tc) => [tc.id, tc])), [teachersState.data]);

  // Rooms are read by staff-level roles only: a teacher gets a refusal, so they simply see no room line.
  const roomsState = useAsync((signal) => (isAdmin ? roomApi.list({ signal }) : Promise.resolve(null)), [isAdmin]);
  const roomsById = useMemo(() => new Map((roomsState.data ?? []).map((r) => [r.id, r])), [roomsState.data]);
  const rooms = roomsState.data ?? null;

  // The groups (each with its course's name) feed the "New session" picker and the template names, so whoever sees either needs them.
  const groupsState = useGroups({ enabled: isAdmin || canManage || showTemplates });
  const activeGroups = (groupsState.data ?? []).filter((g) => g.status === 'ACTIVE');

  // A teacher's own sessions this week, counted from the list itself: the server's own weekly count (`/api/sessions/my-stats`)
  // includes cancelled sessions, which would read as "2 sessions" over a week where both are cancelled.
  const thisMonday = mondayOf(todayISO());
  const thisWeek = useSessionsBetween(thisMonday, addDays(thisMonday, 7), isTeacher);

  const [creating, setCreating] = useState(null); // null | 'new' | { makeupFor: session }
  const [substituting, setSubstituting] = useState(null); // a session, or null
  const [rescheduling, setRescheduling] = useState(null); // a session, or null
  const [cancelling, setCancelling] = useState(null); // a session, or null
  const [requesting, setRequesting] = useState(null); // a session, or null (a teacher asking for a change)
  const [hoursOpen, setHoursOpen] = useState(false);
  const [generating, setGenerating] = useState(false);
  const toast = useToast();

  const runGeneration = async () => {
    setGenerating(true);
    try {
      const summary = await generationApi.trigger();
      toast.success(
        t('timetable.generated', '{count} session(s) created.', { count: summary.created }),
        summary.skippedHoliday || summary.conflicts
          ? t('timetable.generatedDetail', '{holiday} skipped for a holiday, {conflicts} conflict(s).', { holiday: summary.skippedHoliday, conflicts: summary.conflicts })
          : undefined,
      );
      sessionsState.reload();
    } catch (failure) {
      toast.error(t('timetable.actionFailed', 'That could not be done.'), failure.message);
    } finally {
      setGenerating(false);
    }
  };

  const confirmCancel = async () => {
    const session = cancelling;
    setCancelling(null);
    try {
      await sessionApi.cancel(session.id);
      toast.success(t('timetable.sessionCancelled', 'Session cancelled.'));
      sessionsState.reload();
    } catch (failure) {
      toast.error(t('timetable.actionFailed', 'That could not be done.'), failure.message);
    }
  };

  const courseName = (session) => {
    const course = coursesState.data?.get(session.courseId)?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: session.courseId });
    const group = groupNames.get(session.groupId)?.name;
    return group ? `${course} · ${group}` : course;
  };
  /** Runs an action on the open session after closing its details (each action opens a dialog of its own). */
  const act = (open) => {
    const session = selected;
    setSelected(null);
    open(session);
  };
  const visibleSessions = teacherFilter ? weekSessions.filter((s) => String(s.teacherId) === teacherFilter) : weekSessions;
  // A cancelled session that already has a make-up scheduled needs no second one. A make-up usually lands in a later week
  // than the one on screen, so look at everything upcoming as well as the week itself.
  const upcomingState = useAsync((signal) => (canManage ? sessionApi.list({ scope: 'upcoming', signal }) : Promise.resolve([])), [canManage]);
  const madeUp = useMemo(
    () => new Set([...weekSessions, ...(upcomingState.data ?? [])].map((s) => s.makeupForSessionId).filter(Boolean)),
    [weekSessions, upcomingState.data],
  );
  const loading = sessionsState.loading && sessionsState.data === null;
  const viewTabs = forcedView ? null : (
    <Tabs
      className="mb-4"
      label={t('timetable.title', 'Timetable')}
      value={view}
      onChange={setView}
      tabs={[
        { id: 'week', label: t('timetable.weekTab', 'Sessions'), icon: CalendarDays },
        { id: 'templates', label: t('templates.title', 'Weekly templates'), icon: Repeat },
      ]}
    />
  );

  // Sessions that are really happening (planned, or held) — not the cancelled or moved ones.
  const weekHeld = (thisWeek.data ?? []).filter((session) => session.status === 'PLANNED' || session.status === 'COMPLETED').length;
  const weekDropped = (thisWeek.data ?? []).length - weekHeld;

  const headerActions = isTeacher ? (
    <>
      {thisWeek.data && (
        <Badge tone="info">
          {weekHeld > 0
            ? t('timetable.sessionsThisWeek', '{count} session(s) this week', { count: weekHeld })
            : weekDropped > 0
              ? t('timetable.noneThisWeekDropped', 'No sessions this week · {count} cancelled or moved', { count: weekDropped })
              : t('timetable.noneThisWeek', 'No sessions this week')}
        </Badge>
      )}
      <Button variant="outline" size="sm" icon={Clock} onClick={() => setHoursOpen(true)}>
        {t('availability.mine', 'My working hours')}
      </Button>
    </>
  ) : undefined;

  return (
    <>
      <PageHeader
        title={isTeacher ? t('timetable.myTitle', 'My timetable') : t('timetable.title', 'Timetable')}
        description={
          isFamily
            ? user.apiRole === 'PARENT'
              ? t('timetable.parentHint', "Your children's scheduled sessions.")
              : t('timetable.studentHint', 'Your scheduled sessions.')
            : isTeacher
              ? t('timetable.teacherHintClear', 'Your own sessions. Open one to see its details or to ask for a change.')
              : t('timetable.adminHint', "The school's scheduled sessions.")
        }
        actions={headerActions}
      />

      {isFamily ? (
        <FamilySchedule />
      ) : view === 'templates' && showTemplates ? (
        <>
          {viewTabs}
          <TemplatesTab canManage={canManageTemplates} groups={activeGroups} teachers={teachersState.data?.content ?? null} rooms={rooms ?? []} />
        </>
      ) : (
        <>
          {showTemplates && viewTabs}
          <CalendarToolbar
            mode={calendarMode}
            onMode={setCalendarMode}
            anchor={anchor}
            onAnchor={setAnchor}
            actions={
              <>
                {isAdmin && (teachersState.data?.content ?? []).length > 0 && (
                  <Select
                    aria-label={t('timetable.filterTeacher', 'Filter by teacher')}
                    value={teacherFilter}
                    onChange={(event) => setTeacherFilter(event.target.value)}
                    placeholder={t('timetable.allTeachers', 'Every teacher')}
                    options={teachersState.data.content.map((tc) => ({ value: String(tc.id), label: tc.name }))}
                    wrapperClassName="w-56"
                  />
                )}
                {isOwnerOrAdmin && (
                  <Button variant="outline" size="sm" icon={Clock} onClick={() => setHoursOpen(true)} disabled={!teachersState.data}>
                    {t('availability.title', 'Working hours')}
                  </Button>
                )}
                {canManage && (
                  <>
                    <Button variant="outline" size="sm" icon={RefreshCw} loading={generating} onClick={runGeneration}>
                      {t('timetable.generateNow', 'Generate now')}
                    </Button>
                    <Button size="sm" icon={Plus} onClick={() => setCreating('new')}>
                      {t('timetable.newSession', 'New session')}
                    </Button>
                  </>
                )}
              </>
            }
          />

          {sessionsState.error ? (
            <ErrorState error={sessionsState.error} onRetry={sessionsState.reload} />
          ) : loading ? (
            <Skeleton className="h-[34rem] w-full" aria-busy="true" />
          ) : (
            <SessionCalendar
              mode={calendarMode}
              anchor={anchor}
              sessions={visibleSessions}
              loading={sessionsState.loading}
              title={courseName}
              detail={(session) => (isAdmin ? teachersById.get(session.teacherId)?.name : undefined)}
              onSelect={setSelected}
              onPickDay={(date) => {
                setAnchor(date);
                setCalendarMode('week');
              }}
            />
          )}
          {!loading && !sessionsState.error && visibleSessions.length === 0 && (
            <p className="mt-3 text-sm text-slate-500">{t('timetable.nothingInPeriod', 'No sessions are scheduled in this period.')}</p>
          )}

          <Modal
            open={Boolean(selected)}
            onClose={() => setSelected(null)}
            size="md"
            title={selected ? courseName(selected) : ''}
            description={selected ? formatDate(selected.startTime, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }) : undefined}
          >
            {selected && (
              <ul>
                <SessionRow
                  session={selected}
                  course={coursesState.data?.get(selected.courseId)}
                  group={groupNames.get(selected.groupId)}
                  teacher={teachersById.get(selected.teacherId)}
                  room={roomsById.get(selected.roomId)}
                  originalTeacher={selected.originalTeacherId ? teachersById.get(selected.originalTeacherId) : null}
                  isAdmin={isAdmin}
                  canManage={canManage}
                  canSubstitute={canManage && isOwnerOrAdmin}
                  canRequestChange={isTeacher}
                  hasMakeup={madeUp.has(selected.id)}
                  // An action opens its own dialog, so this one closes first.
                  onSubstitute={() => act(setSubstituting)}
                  onReschedule={() => act(setRescheduling)}
                  onCancel={() => act(setCancelling)}
                  onMakeup={() => act((session) => setCreating({ makeupFor: session }))}
                  onRequestChange={() => act(setRequesting)}
                />
              </ul>
            )}
          </Modal>

          {canManage && (
            <>
              <CreateSessionModal
                key={creating?.makeupFor ? `makeup-${creating.makeupFor.id}` : String(Boolean(creating))}
                open={Boolean(creating)}
                makeupFor={creating?.makeupFor ?? null}
                groups={activeGroups}
                rooms={rooms}
                teacherName={(id) => teachersById.get(id)?.name}
                roomName={(id) => roomsById.get(id)?.name}
                onClose={() => setCreating(null)}
                onCreated={() => {
                  setCreating(null);
                  sessionsState.reload();
                  upcomingState.reload();
                  toast.success(t('timetable.sessionCreated', 'Session created.'));
                }}
              />
              {isOwnerOrAdmin && (
                <SubstituteModal
                  key={`substitute-${substituting?.id ?? 'none'}`}
                  open={Boolean(substituting)}
                  session={substituting}
                  teachers={teachersState.data?.content ?? []}
                  onClose={() => setSubstituting(null)}
                  onSaved={() => {
                    setSubstituting(null);
                    sessionsState.reload();
                    toast.success(t('timetable.substituted', 'Substitute teacher assigned.'));
                  }}
                />
              )}
              <RescheduleModal key={rescheduling?.id ?? 'none'} open={Boolean(rescheduling)} session={rescheduling} rooms={rooms} teacherName={(id) => teachersById.get(id)?.name} roomName={(id) => roomsById.get(id)?.name} onClose={() => setRescheduling(null)} onSaved={() => { setRescheduling(null); sessionsState.reload(); toast.success(t('timetable.sessionRescheduled', 'Session rescheduled.')); }} />
              <ConfirmDialog
                open={Boolean(cancelling)}
                onClose={() => setCancelling(null)}
                tone="danger"
                title={t('timetable.cancelTitle', 'Cancel this session?')}
                message={t('timetable.cancelMessage', 'Students and the teacher keep their attendance and grade history; the session just stops happening.')}
                confirmLabel={t('timetable.cancelSession', 'Cancel session')}
                onConfirm={confirmCancel}
              />
            </>
          )}

          {isTeacher && (
            <RequestChangeModal
              key={`request-${requesting?.id ?? 'none'}`}
              open={Boolean(requesting)}
              session={requesting}
              courseName={requesting ? courseName(requesting) : ''}
              onClose={() => setRequesting(null)}
              onSent={() => {
                setRequesting(null);
                toast.success(t('timetable.requestSent', 'Request sent to the school.'), t('timetable.requestSentHint', 'Nothing changes until a reviewer decides.'));
              }}
            />
          )}
        </>
      )}

      {(isTeacher || isOwnerOrAdmin) && (
        <AvailabilityModal
          key={`hours-${hoursOpen}`}
          open={hoursOpen}
          onClose={() => setHoursOpen(false)}
          teacherId={isTeacher ? user.apiUserId : null}
          teachers={isTeacher ? null : (teachersState.data?.content ?? [])}
        />
      )}
    </>
  );
}

function SessionRow({
  session,
  course,
  group,
  teacher,
  originalTeacher,
  room,
  isAdmin,
  canManage,
  canSubstitute,
  canRequestChange,
  hasMakeup,
  onSubstitute,
  onReschedule,
  onCancel,
  onMakeup,
  onRequestChange,
}) {
  const { t, formatDate } = useI18n();
  const time = (iso) => formatDate(iso, { hour: '2-digit', minute: '2-digit' });
  const statuses = sessionStatusLabels(t);

  return (
    <li className="flex flex-wrap items-center justify-between gap-3 py-3">
      <div className="min-w-0">
        <p className="font-medium text-slate-900" dir="ltr">
          {time(session.startTime)} – {time(session.endTime)}
        </p>
        <p className="truncate text-sm text-slate-600">
          {course?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: session.courseId })}
          {group && ` · ${group.name}`}
          {isAdmin && teacher && ` · ${teacher.name}`}
        </p>
        {isAdmin && session.roomId && <p className="text-xs text-slate-500">{room ? room.name : t('timetable.room', 'Room #{id}', { id: session.roomId })}</p>}
        {session.originalTeacherId && session.originalTeacherId !== session.teacherId && (
          <p className="text-xs text-warning-700 dark:text-warning-300">
            {t('timetable.substituteFor', 'Substitute for {name}', { name: originalTeacher?.name ?? `#${session.originalTeacherId}` })}
          </p>
        )}
        {session.makeupForSessionId && <p className="text-xs text-slate-500">{t('timetable.makeupLabel', 'Make-up session')}</p>}
      </div>
      <div className="flex shrink-0 flex-wrap items-center justify-end gap-2">
        {session.status !== 'PLANNED' && (
          <Badge tone={SESSION_STATUS_TONE[session.status] ?? 'neutral'} dot>
            {statuses[session.status] ?? session.status}
          </Badge>
        )}
        {canRequestChange && session.status === 'PLANNED' && (
          <Button size="sm" variant="ghost" icon={MessageSquarePlus} onClick={onRequestChange}>
            {t('timetable.requestChange', 'Request a change')}
          </Button>
        )}
        {canManage && session.status === 'PLANNED' && (
          <>
            {canSubstitute && (
              <Button size="sm" variant="ghost" icon={UserRound} onClick={onSubstitute}>
                {t('timetable.substitute', 'Substitute')}
              </Button>
            )}
            <Button size="sm" variant="ghost" icon={CalendarClock} onClick={onReschedule}>
              {t('timetable.reschedule', 'Reschedule')}
            </Button>
            <Button size="sm" variant="ghost" icon={Ban} onClick={onCancel}>
              {t('timetable.cancelSession', 'Cancel session')}
            </Button>
          </>
        )}
        {canManage && session.status === 'CANCELLED' && !hasMakeup && (
          <Button size="sm" variant="ghost" icon={RotateCcw} onClick={onMakeup}>
            {t('timetable.scheduleMakeup', 'Schedule a make-up')}
          </Button>
        )}
      </div>
    </li>
  );
}

/**
 * A new session for a course — or, from a cancelled session's "Schedule a make-up", a session linked to it (the server
 * only accepts a make-up for a CANCELLED session, so that is the only place the link is offered).
 */
function CreateSessionModal({ open, makeupFor, groups, rooms, teacherName, roomName, onClose, onCreated }) {
  const { t, formatDate } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const validate = (v) => ({
    groupId: v.groupId ? '' : t('form.required', 'This field is required'),
    startTime: v.startTime ? '' : t('form.required', 'This field is required'),
    endTime: v.startTime && v.endTime && v.endTime <= v.startTime ? t('timetable.endAfterStart', 'Must end after it starts.') : '',
  });
  const form = useForm({ groupId: makeupFor ? String(makeupFor.groupId) : '', startTime: '', endTime: '', roomId: makeupFor?.roomId ? String(makeupFor.roomId) : '' }, validate);
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await sessionApi.create({
        groupId: Number(v.groupId),
        startTime: v.startTime,
        endTime: v.endTime || undefined,
        roomId: v.roomId ? Number(v.roomId) : undefined,
        makeupForSessionId: makeupFor ? makeupFor.id : undefined,
      });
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
      title={makeupFor ? t('timetable.scheduleMakeup', 'Schedule a make-up') : t('timetable.newSession', 'New session')}
      description={
        makeupFor
          ? t('timetable.makeupHint', 'Replaces the session cancelled on {date}.', { date: formatDate(makeupFor.startTime, { weekday: 'long', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) })
          : undefined
      }
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="new-session-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="new-session-form" onSubmit={submit} noValidate className="space-y-4">
        <ScheduleFailure failure={failure} teacherName={teacherName} roomName={roomName} onUseTime={(time) => { form.setValue('startTime', time); form.setValue('endTime', ''); setFailure(null); }} />
        <Select
          label={t('groups.name', 'Group')}
          required
          disabled={Boolean(makeupFor)}
          {...form.bind('groupId')}
          error={form.errors.groupId}
          placeholder={t('common.select', 'Select…')}
          options={groups.map((g) => ({ value: String(g.id), label: `${g.courseName} · ${g.name}` }))}
        />
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('timetable.startTime', 'Start')} type="datetime-local" required {...form.bind('startTime')} error={form.errors.startTime} />
          <Input label={t('timetable.endTime', 'End')} type="datetime-local" {...form.bind('endTime')} error={form.errors.endTime} hint={t('timetable.endTimeHint', 'Defaults to 1 hour after start.')} />
        </div>
        {rooms && <Select label={t('timetable.roomField', 'Room')} {...form.bind('roomId')} placeholder={t('timetable.noRoom', 'No room')} options={rooms.map((r) => ({ value: String(r.id), label: r.name }))} />}
      </form>
    </Modal>
  );
}

/**
 * Puts another teacher in front of one session. Needs the teacher list, which only owners and administrators have — the
 * server refuses it to a branch manager or front desk even when they hold MANAGE_SESSIONS — so the action is only offered there.
 */
function SubstituteModal({ open, session, teachers, onClose, onSaved }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [teacherId, setTeacherId] = useState('');
  const options = teachers.filter((teacher) => teacher.id !== session?.teacherId).map((teacher) => ({ value: String(teacher.id), label: teacher.name }));
  const close = () => !busy && onClose();
  const submit = async (event) => {
    event.preventDefault();
    if (!teacherId) return;
    setBusy(true);
    setFailure(null);
    try {
      await sessionApi.substitute(session.id, { substituteTeacherId: Number(teacherId) });
      onSaved();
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
      title={t('timetable.substitute', 'Substitute')}
      description={t('timetable.substituteHint', 'Another teacher takes this one session. The usual teacher stays on record.')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="substitute-form" loading={busy} disabled={!teacherId}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="substitute-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Select label={t('classes.teacher', 'Teacher')} required value={teacherId} onChange={(event) => setTeacherId(event.target.value)} placeholder={t('common.select', 'Select…')} options={options} />
      </form>
    </Modal>
  );
}

function RescheduleModal({ open, session, rooms, teacherName, roomName, onClose, onSaved }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const validate = (v) => ({
    newStartTime: v.newStartTime ? '' : t('form.required', 'This field is required'),
    newEndTime: v.newStartTime && v.newEndTime && v.newEndTime <= v.newStartTime ? t('timetable.endAfterStart', 'Must end after it starts.') : '',
  });
  const form = useForm(
    { newStartTime: session?.startTime?.slice(0, 16) ?? '', newEndTime: '', newRoomId: session?.roomId ? String(session.roomId) : '' },
    validate,
  );
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await sessionApi.reschedule(session.id, {
        newStartTime: v.newStartTime,
        newEndTime: v.newEndTime || undefined,
        newRoomId: v.newRoomId ? Number(v.newRoomId) : undefined,
      });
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
      title={t('timetable.rescheduleTitle', 'Reschedule session')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="reschedule-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="reschedule-form" onSubmit={submit} noValidate className="space-y-4">
        <ScheduleFailure failure={failure} teacherName={teacherName} roomName={roomName} onUseTime={(time) => { form.setValue('newStartTime', time); form.setValue('newEndTime', ''); setFailure(null); }} />
        <Input label={t('timetable.newStartTime', 'New start')} type="datetime-local" required {...form.bind('newStartTime')} error={form.errors.newStartTime} />
        <Input label={t('timetable.endTime', 'End')} type="datetime-local" {...form.bind('newEndTime')} error={form.errors.newEndTime} hint={t('timetable.endTimeHint', 'Defaults to 1 hour after start.')} />
        {rooms && <Select label={t('timetable.roomField', 'Room')} {...form.bind('newRoomId')} placeholder={t('timetable.noRoom', 'No room')} options={rooms.map((r) => ({ value: String(r.id), label: r.name }))} />}
      </form>
    </Modal>
  );
}
