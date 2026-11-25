import { useState } from 'react';
import { Archive, LayoutGrid, Pencil, Plus, Users } from 'lucide-react';
import { groupApi } from '@/api/groupApi';
import { userAdminApi } from '@/api/userAdminApi';
import { GroupRoster } from '@/components/enrollment/GroupRoster';
import { Button } from '@/components/ui/Button';
import { DataTable } from '@/components/ui/DataTable';
import { ErrorState } from '@/components/ui/ErrorState';
import { Input, Select } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { isAdminLevel } from '@/utils/permissions';

/**
 * The groups of one course (`GET /api/courses/{courseId}/groups`): each has a teacher and a capacity, and students are enrolled in a group, not in the course.
 * Adding, editing and archiving a group need MANAGE_COURSES (`canManage`); enrolling and withdrawing need MANAGE_ENROLLMENTS (`canEnroll`). Choosing a
 * teacher is for owners and administrators (the server refuses the teacher list to everyone else), so only they add a group; a branch manager or front desk
 * holding MANAGE_COURSES renames a group or changes its capacity. A group's roster opens from its row for owners, administrators and the group's own
 * teacher; anyone else who may enrol can still add a student by name.
 */
export function CourseGroupsModal({ course, canManage, canEnroll, onClose, onChanged }) {
  const { t } = useI18n();
  const toast = useToast();
  const { user } = useAuth();
  const isAdmin = isAdminLevel(user);
  const open = Boolean(course);
  const groups = useAsync((signal) => (open ? groupApi.listByCourse(course.id, { signal }) : Promise.resolve(null)), [open, course?.id]);
  const teachers = useAsync((signal) => (open && isAdmin ? userAdminApi.search({ role: 'TEACHER', size: 200, sort: 'name,asc' }, { signal }) : Promise.resolve(null)), [open, isAdmin]);
  const [editing, setEditing] = useState(null); // null | 'new' | a group
  const [roster, setRoster] = useState(null);
  const [archiving, setArchiving] = useState(null);

  const teacherName = (id) => teachers.data?.content?.find((teacher) => teacher.id === id)?.name ?? (id === user.id ? user.name : t('reports.teacherNumber', 'Teacher #{id}', { id }));
  const changed = () => {
    groups.reload();
    onChanged?.();
  };

  const confirmArchive = async () => {
    const group = archiving;
    setArchiving(null);
    try {
      await groupApi.archive(group.id);
      toast.success(t('groups.archived', '{name} is archived.', { name: group.name }));
      changed();
    } catch (error) {
      toast.error(t('groups.archiveFailed', 'Could not archive this group.'), error.message);
    }
  };

  const columns = [
    { key: 'name', header: t('groups.name', 'Group'), render: (row) => <span className="font-semibold text-slate-900">{row.name}</span> },
    { key: 'teacher', header: t('classes.teacher', 'Teacher'), render: (row) => teacherName(row.teacherId) },
    { key: 'enrolled', header: t('courses.enrolled', 'Enrolled'), render: (row) => `${row.enrolledCount} / ${row.capacity}` },
  ];
  const canSeeRoster = (group) => isAdmin || group.teacherId === user.id;
  const rowActions = (row) => [
    ...(canEnroll || canSeeRoster(row) ? [{ label: t('courses.enrollments', 'Students'), icon: Users, onClick: () => setRoster(row) }] : []),
    ...(canManage ? [{ label: t('common.edit', 'Edit'), icon: Pencil, onClick: () => setEditing(row) }] : []),
    ...(canManage ? [{ label: t('courses.archive', 'Archive'), icon: Archive, tone: 'danger', onClick: () => setArchiving(row) }] : []),
  ];

  const current = roster ? (groups.data ?? []).find((group) => group.id === roster.id) ?? roster : null;

  return (
    <>
      <Modal
        open={open}
        onClose={onClose}
        size="lg"
        title={t('groups.of', 'Groups — {name}', { name: course?.name ?? '' })}
        description={t('groups.hint', 'Students are enrolled in a group of the course, each with its own teacher and capacity.')}
      >
        {canManage && isAdmin && (
          <div className="mb-4 flex justify-end">
            <Button size="sm" icon={Plus} onClick={() => setEditing('new')}>
              {t('groups.new', 'New group')}
            </Button>
          </div>
        )}
        {groups.error ? (
          <ErrorState error={groups.error} onRetry={groups.reload} />
        ) : groups.data === null ? (
          <div className="space-y-3" aria-busy="true">
            {Array.from({ length: 2 }, (_, index) => (
              <Skeleton key={index} className="h-14 w-full" />
            ))}
          </div>
        ) : (
          <DataTable
            caption={t('groups.title', 'Groups')}
            columns={columns}
            data={groups.data}
            emptyIcon={LayoutGrid}
            emptyTitle={t('groups.empty', 'No groups yet')}
            emptyDescription={canManage && isAdmin ? t('groups.emptyHint', 'Add the first group, then enrol students in it.') : undefined}
            rowActions={rowActions}
          />
        )}
      </Modal>

      {canManage && (
        <GroupFormModal
          key={editing?.id ?? String(Boolean(editing))}
          open={Boolean(editing)}
          courseId={course?.id}
          group={editing === 'new' ? null : editing}
          isAdmin={isAdmin}
          teachers={teachers.data?.content ?? []}
          onClose={() => setEditing(null)}
          onSaved={(created) => {
            setEditing(null);
            changed();
            toast.success(created ? t('groups.created', 'Group created.') : t('groups.saved', 'Group saved.'));
          }}
        />
      )}
      <Modal open={Boolean(current)} onClose={() => setRoster(null)} size="lg" title={t('groups.studentsOf', 'Students — {name}', { name: current ? `${course?.name} · ${current.name}` : '' })}>
        {current && (
          <GroupRoster
            key={current.id}
            bare
            groupId={current.id}
            canManage={canEnroll}
            canRead={canSeeRoster(current)}
            onChanged={changed}
          />
        )}
      </Modal>
      <ConfirmDialog
        open={Boolean(archiving)}
        onClose={() => setArchiving(null)}
        onConfirm={confirmArchive}
        tone="danger"
        title={t('groups.archiveTitle', 'Archive this group?')}
        message={t('groups.archiveMessage', '{name} disappears from the lists and takes no new students. Its enrolments and history stay.', { name: archiving?.name })}
        confirmLabel={t('courses.archive', 'Archive')}
      />
    </>
  );
}

function GroupFormModal({ open, courseId, group, isAdmin, teachers, onClose, onSaved }) {
  const { t } = useI18n();
  const editing = Boolean(group);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const required = t('form.required', 'This field is required');

  const form = useForm({ name: group?.name ?? '', capacity: group ? String(group.capacity) : '15', teacherId: '' }, (v) => ({
    name: v.name.trim() ? '' : required,
    capacity: Number(v.capacity) >= 1 ? '' : t('classes.capacityInvalid', 'Must be at least 1.'),
    teacherId: !editing && !v.teacherId ? required : '',
  }));
  const close = () => {
    if (!busy) onClose();
  };
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      if (!editing) {
        await groupApi.create(courseId, { name: v.name.trim(), teacherId: Number(v.teacherId), capacity: Number(v.capacity) });
        onSaved(true);
        return;
      }
      const changes = {};
      if (v.name.trim() !== group.name) changes.name = v.name.trim();
      if (Number(v.capacity) !== group.capacity) changes.capacity = Number(v.capacity);
      if (v.teacherId && Number(v.teacherId) !== group.teacherId) changes.teacherId = Number(v.teacherId);
      if (Object.keys(changes).length) await groupApi.patch(group.id, changes);
      onSaved(false);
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
      title={editing ? t('groups.editTitle', 'Edit group') : t('groups.new', 'New group')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="group-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="group-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('groups.name', 'Group')} required {...form.bind('name')} error={form.errors.name || failure?.fieldMessage?.('name')} />
          <Input label={t('classes.capacity', 'Capacity')} type="number" min="1" required {...form.bind('capacity')} error={form.errors.capacity || failure?.fieldMessage?.('capacity')} />
        </div>
        {isAdmin && (
          <Select
            label={t('classes.teacher', 'Teacher')}
            required={!editing}
            {...form.bind('teacherId')}
            error={form.errors.teacherId || failure?.fieldMessage?.('teacherId')}
            placeholder={editing ? t('courses.keepTeacher', 'Keep the current teacher') : t('common.select', 'Select…')}
            options={teachers.map((teacher) => ({ value: String(teacher.id), label: teacher.name }))}
          />
        )}
      </form>
    </Modal>
  );
}
