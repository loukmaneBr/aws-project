import { useState } from 'react';
import { ChevronUp, History, Pencil, Plus, Repeat } from 'lucide-react';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { AsyncView } from '@/components/ui/AsyncView';
import { ErrorState } from '@/components/ui/ErrorState';
import { Checkbox, Input, Select } from '@/components/ui/Input';
import { ScheduleFailure } from '@/components/timetable/ScheduleFailure';
import { Modal } from '@/components/ui/Modal';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { todayISO } from '@/utils/dates';
import { dayLabels } from '@/utils/labels';
import { generationApi } from '@/api/generationApi';
import { scheduleTemplateApi } from '@/api/scheduleTemplateApi';

const WEEKDAYS = [
  ['MONDAY', 'mon'],
  ['TUESDAY', 'tue'],
  ['WEDNESDAY', 'wed'],
  ['THURSDAY', 'thu'],
  ['FRIDAY', 'fri'],
  ['SATURDAY', 'sat'],
  ['SUNDAY', 'sun'],
];

const hhmm = (time) => (time ?? '').slice(0, 5);
const addMinutes = (time, minutes) => {
  const [h, m] = hhmm(time).split(':').map(Number);
  const total = h * 60 + m + minutes;
  return `${String(Math.floor(total / 60) % 24).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`;
};

/**
 * The recurring weekly rules sessions are generated from. Anyone who reaches the timetable as a school role can read
 * them (a teacher holding MANAGE_SCHEDULE_TEMPLATES reaches this tab too, and gets the normal "not available" state where the server refuses the list);
 * creating and editing need MANAGE_SCHEDULE_TEMPLATES (`canManage`). A template belongs to a group (`groups`, each with its `courseName`). The teacher
 * defaults to the group's own; overriding it needs the teacher list, which only owners and administrators have (`teachers`, null otherwise). Editing opens on
 * the template read afresh (`GET /api/schedule-templates/{id}`).
 */
export function TemplatesTab({ canManage, groups, teachers, rooms }) {
  const { t, formatDate } = useI18n();
  const toast = useToast();
  const templates = useAsync((signal) => scheduleTemplateApi.list({ signal }), []);
  const [editing, setEditing] = useState(null); // null | 'new' | a template
  const [showingRuns, setShowingRuns] = useState(null); // the template whose recent runs are open, or null
  const days = dayLabels(t);
  const groupLabel = (template) => {
    const group = groups.find((entry) => entry.id === template.groupId);
    return group ? `${group.courseName} · ${group.name}` : t('timetable.unknownCourse', 'Course #{id}', { id: template.courseId });
  };
  // The dialog opens on the template as the server holds it now, not on the row as it was listed.
  const startEdit = async (template) => {
    try {
      setEditing(await scheduleTemplateApi.get(template.id));
    } catch (error) {
      toast.error(t('timetable.actionFailed', 'That could not be done.'), error.message);
    }
  };
  const teacherName = (id) => teachers?.find((teacher) => teacher.id === id)?.name ?? t('reports.teacherNumber', 'Teacher #{id}', { id });
  const roomName = (id) => rooms.find((room) => room.id === id)?.name ?? t('timetable.room', 'Room #{id}', { id });

  return (
    <Card>
      <CardHeader
        title={t('templates.title', 'Weekly templates')}
        description={t('templates.hint', 'Each rule repeats every week; sessions are created from them ahead of time.')}
        action={
          canManage && (
            <Button size="sm" icon={Plus} onClick={() => setEditing('new')}>
              {t('templates.new', 'New template')}
            </Button>
          )
        }
      />
      {templates.error ? (
        <ErrorState error={templates.error} onRetry={templates.reload} />
      ) : templates.data === null ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 3 }, (_, index) => (
            <Skeleton key={index} className="h-14 w-full" />
          ))}
        </div>
      ) : templates.data.length === 0 ? (
        <EmptyState icon={Repeat} title={t('templates.empty', 'No templates yet')} description={canManage ? t('templates.emptyHint', 'Add the first weekly rule to start generating sessions.') : undefined} />
      ) : (
        <ul className="divide-y divide-slate-100">
          {templates.data.map((template) => {
            const weekdayKey = WEEKDAYS.find(([name]) => name === template.weekday)?.[1];
            return (
              <li key={template.id} className="py-3">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div className="min-w-0">
                    <p className="truncate font-medium text-slate-900">{groupLabel(template)}</p>
                    <p className="text-sm text-slate-600" dir="ltr">
                      {days[weekdayKey] ?? template.weekday} · {hhmm(template.startTime)} – {addMinutes(template.startTime, template.durationMinutes)}
                    </p>
                    <p className="text-xs text-slate-500">
                      {[
                        teachers ? teacherName(template.teacherId) : null,
                        template.roomId ? roomName(template.roomId) : null,
                        template.activeUntil
                          ? t('templates.period', '{from} to {to}', { from: formatDate(template.activeFrom), to: formatDate(template.activeUntil) })
                          : t('templates.from', 'from {from}', { from: formatDate(template.activeFrom) }),
                      ]
                        .filter(Boolean)
                        .join(' · ')}
                    </p>
                  </div>
                  <div className="flex shrink-0 items-center gap-2">
                    <Button size="sm" variant="ghost" icon={showingRuns === template.id ? ChevronUp : History} onClick={() => setShowingRuns(showingRuns === template.id ? null : template.id)} aria-expanded={showingRuns === template.id}>
                      {t('templates.runs', 'Recent runs')}
                    </Button>
                    <Badge tone={template.active ? 'success' : 'neutral'} dot>
                      {template.active ? t('status.active', 'Active') : t('status.inactive', 'Inactive')}
                    </Badge>
                    {canManage && (
                      <Button size="sm" variant="ghost" icon={Pencil} onClick={() => startEdit(template)}>
                        {t('common.edit', 'Edit')}
                      </Button>
                    )}
                  </div>
                </div>
                {showingRuns === template.id && <TemplateRuns templateId={template.id} />}
              </li>
            );
          })}
        </ul>
      )}

      {canManage && (
        <TemplateModal
          key={editing?.id ?? String(Boolean(editing))}
          open={Boolean(editing)}
          template={editing === 'new' ? null : editing}
          groups={groups}
          teachers={teachers}
          rooms={rooms}
          onClose={() => setEditing(null)}
          onSaved={(created) => {
            setEditing(null);
            toast.success(created ? t('templates.created', 'Template created.') : t('templates.saved', 'Template saved.'));
            templates.reload();
          }}
        />
      )}
    </Card>
  );
}

function TemplateModal({ open, template, groups, teachers, rooms, onClose, onSaved }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const editing = Boolean(template);
  const days = dayLabels(t);
  const required = t('form.required', 'This field is required');

  const form = useForm(
    {
      groupId: template ? String(template.groupId) : '',
      teacherId: template?.teacherId ? String(template.teacherId) : '',
      roomId: template?.roomId ? String(template.roomId) : '',
      weekday: template?.weekday ?? 'MONDAY',
      startTime: template ? hhmm(template.startTime) : '',
      durationMinutes: template ? String(template.durationMinutes) : '60',
      activeFrom: template?.activeFrom ?? todayISO(),
      activeUntil: template?.activeUntil ?? '',
      active: template ? template.active : true,
    },
    (v) => ({
      groupId: editing || v.groupId ? '' : required,
      startTime: v.startTime ? '' : required,
      durationMinutes: Number(v.durationMinutes) >= 1 ? '' : t('templates.durationRequired', 'Enter at least 1 minute.'),
      activeFrom: v.activeFrom ? '' : required,
      activeUntil: v.activeUntil && v.activeFrom && v.activeUntil < v.activeFrom ? t('templates.untilAfterFrom', 'Must not end before it starts.') : '',
    }),
  );

  const close = () => {
    if (!busy) onClose();
  };
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      const common = {
        teacherId: v.teacherId ? Number(v.teacherId) : undefined,
        roomId: v.roomId ? Number(v.roomId) : undefined,
        weekday: v.weekday,
        startTime: v.startTime,
        durationMinutes: Number(v.durationMinutes),
        activeFrom: v.activeFrom,
        activeUntil: v.activeUntil || undefined,
      };
      if (editing) await scheduleTemplateApi.update(template.id, { ...common, active: v.active });
      else await scheduleTemplateApi.create({ ...common, groupId: Number(v.groupId) });
      onSaved(!editing);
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
      title={editing ? t('templates.editTitle', 'Edit template') : t('templates.new', 'New template')}
      description={editing ? t('templates.editHint', 'Only future, unmarked sessions it created are changed; past ones and any with attendance stay as they are.') : undefined}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="template-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="template-form" onSubmit={submit} noValidate className="space-y-4">
        <ScheduleFailure failure={failure} teacherName={(id) => teachers?.find((teacher) => teacher.id === id)?.name} roomName={(id) => rooms.find((room) => room.id === id)?.name} />
        <Select
          label={t('groups.name', 'Group')}
          required
          disabled={editing}
          {...form.bind('groupId')}
          error={form.errors.groupId}
          placeholder={t('common.select', 'Select…')}
          options={groups.map((group) => ({ value: String(group.id), label: `${group.courseName} · ${group.name}` }))}
        />
        <div className="grid gap-4 sm:grid-cols-2">
          <Select label={t('templates.weekday', 'Day')} required {...form.bind('weekday')} options={WEEKDAYS.map(([value, key]) => ({ value, label: days[key] }))} />
          <Input label={t('timetable.startTime', 'Start')} type="time" required {...form.bind('startTime')} error={form.errors.startTime} />
        </div>
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('templates.duration', 'Minutes')} type="number" min="1" step="5" required {...form.bind('durationMinutes')} error={form.errors.durationMinutes} />
          <Select label={t('timetable.roomField', 'Room')} {...form.bind('roomId')} placeholder={t('timetable.noRoom', 'No room')} options={rooms.map((room) => ({ value: String(room.id), label: room.name }))} />
        </div>
        {teachers && (
          <Select
            label={t('classes.teacher', 'Teacher')}
            {...form.bind('teacherId')}
            placeholder={t('templates.courseTeacher', 'The group’s own teacher')}
            options={teachers.map((teacher) => ({ value: String(teacher.id), label: teacher.name }))}
          />
        )}
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('templates.activeFrom', 'Starts')} type="date" required {...form.bind('activeFrom')} error={form.errors.activeFrom} />
          <Input label={t('templates.activeUntil', 'Ends')} type="date" {...form.bind('activeUntil')} error={form.errors.activeUntil} hint={t('templates.activeUntilHint', 'Leave empty to repeat for ever.')} />
        </div>
        {editing && <Checkbox label={t('templates.active', 'Keep generating sessions')} checked={form.values.active} onChange={() => form.setValue('active', !form.values.active)} />}
      </form>
    </Modal>
  );
}

const RUN_TONE = { CREATED: 'success', SKIPPED_HOLIDAY: 'neutral', CONFLICT: 'danger' };

/**
 * What each generation run did for one template, per date: a session was created, the day was skipped because it is a
 * holiday, or it was blocked because the teacher or room was already busy. Nothing is ever dropped silently, so this answers
 * "why is there no session on that day?".
 */
function TemplateRuns({ templateId }) {
  const { t, formatDate } = useI18n();
  const runs = useAsync((signal) => generationApi.ledger(templateId, { signal }), [templateId]);
  const labels = {
    CREATED: t('templates.runCreated', 'Session created'),
    SKIPPED_HOLIDAY: t('templates.runHoliday', 'Skipped: holiday'),
    CONFLICT: t('templates.runConflict', 'Blocked: teacher or room already busy'),
  };
  return (
    <div className="mt-3 rounded-lg bg-slate-50 px-4 py-3 dark:bg-slate-800/50">
      <AsyncView state={runs} rows={2} rowClassName="h-8 w-full">
        {(rows) =>
          rows.length === 0 ? (
            <p className="text-sm text-slate-500">{t('templates.noRuns', 'No runs yet — sessions are created ahead of time each night, or when you press Generate now.')}</p>
          ) : (
            <ul className="space-y-1.5">
              {[...rows]
                .sort((a, b) => b.occurrenceDate.localeCompare(a.occurrenceDate))
                .slice(0, 20)
                .map((row) => (
                  <li key={row.id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
                    <span className="text-slate-700" dir="ltr">{formatDate(row.occurrenceDate, { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })}</span>
                    <Badge tone={RUN_TONE[row.outcome] ?? 'neutral'} dot>
                      {labels[row.outcome] ?? row.outcome}
                    </Badge>
                  </li>
                ))}
            </ul>
          )
        }
      </AsyncView>
    </div>
  );
}
