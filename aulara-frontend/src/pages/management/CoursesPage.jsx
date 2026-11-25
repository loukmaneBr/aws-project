import { useState } from 'react';
import { Archive, GraduationCap, LayoutGrid, Pencil, Plus } from 'lucide-react';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { courseApi } from '@/api/courseApi';
import { CourseGroupsModal } from '@/components/enrollment/CourseGroupsModal';
import { Button } from '@/components/ui/Button';
import { DataTable } from '@/components/ui/DataTable';
import { ErrorState } from '@/components/ui/ErrorState';
import { Input, Select } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { hasCapability, isAdminLevel } from '@/utils/permissions';

/**
 * The school's courses. A course is only a name and an optional branch; its teacher and capacity live on its groups, which open from the row. Creating, editing and
 * archiving a course (and its groups) need MANAGE_COURSES; enrolling and withdrawing students in a group need MANAGE_ENROLLMENTS. Choosing a teacher and
 * seeing a group's roster are owners' and administrators' (and the group's teacher's), so a branch manager or front desk can edit a course and enrol a student by
 * name, but only an owner or administrator adds a group.
 */
export default function CoursesPage() {
  const { t } = useI18n();
  const toast = useToast();
  const { user } = useAuth();
  const canManage = hasCapability(user, 'MANAGE_COURSES');
  const canEnroll = hasCapability(user, 'MANAGE_ENROLLMENTS');

  const courses = useAsync((signal) => courseApi.list({ signal }), []);
  const campuses = useAsync((signal) => tenantOrganizationApi.branches({ signal }), []);

  const [editing, setEditing] = useState(null); // null | 'new' | a course
  const [grouping, setGrouping] = useState(null);
  const [archiving, setArchiving] = useState(null);

  const campusName = (id) => (id ? campuses.data?.find((c) => c.id === id)?.name ?? `#${id}` : t('classes.branchWhole', 'Whole school'));
  const showCampus = (campuses.data ?? []).length > 1;

  const confirmArchive = async () => {
    const course = archiving;
    setArchiving(null);
    try {
      await courseApi.archive(course.id);
      toast.success(t('courses.archived', '{name} is archived.', { name: course.name }));
      courses.reload();
    } catch (error) {
      toast.error(t('courses.archiveFailed', 'Could not archive this course.'), error.message);
    }
  };

  const columns = [
    { key: 'name', header: t('courses.name', 'Course'), render: (row) => <span className="font-semibold text-slate-900">{row.name}</span> },
    ...(showCampus ? [{ key: 'campus', header: t('classes.branch', 'Branch'), render: (row) => campusName(row.branchId) }] : []),
    { key: 'enrolled', header: t('courses.enrolled', 'Enrolled'), render: (row) => row.enrolledCount },
  ];

  const rowActions = (row) => [
    { label: t('groups.title', 'Groups'), icon: LayoutGrid, onClick: () => setGrouping(row) },
    ...(canManage ? [{ label: t('common.edit', 'Edit'), icon: Pencil, onClick: () => setEditing(row) }] : []),
    ...(canManage ? [{ label: t('courses.archive', 'Archive'), icon: Archive, tone: 'danger', onClick: () => setArchiving(row) }] : []),
  ];

  return (
    <>
      <PageHeader
        title={t('courses.title', 'Courses')}
        description={t('courses.subtitle', 'The courses your school offers.')}
        actions={
          canManage && (
            <Button icon={Plus} onClick={() => setEditing('new')}>
              {t('courses.new', 'New course')}
            </Button>
          )
        }
      />
      {courses.error ? (
        <ErrorState error={courses.error} onRetry={courses.reload} />
      ) : courses.data === null ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 4 }, (_, index) => (
            <Skeleton key={index} className="h-14 w-full" />
          ))}
        </div>
      ) : (
        <DataTable
          caption={t('courses.title', 'Courses')}
          columns={columns}
          data={courses.data}
          emptyIcon={GraduationCap}
          emptyTitle={t('courses.empty', 'No courses yet')}
          emptyDescription={canManage ? t('courses.emptyHint', 'Add the first course.') : undefined}
          rowActions={rowActions}
        />
      )}

      {canManage && (
        <CourseFormModal
          key={editing?.id ?? String(Boolean(editing))}
          open={Boolean(editing)}
          course={editing === 'new' ? null : editing}
          isAdmin={isAdminLevel(user)}
          campuses={campuses.data ?? []}
          onClose={() => setEditing(null)}
          onSaved={(created) => {
            setEditing(null);
            courses.reload();
            toast.success(created ? t('courses.created', 'Course created.') : t('courses.saved', 'Course saved.'));
          }}
        />
      )}
      <CourseGroupsModal key={`groups-${grouping?.id ?? 'none'}`} course={grouping ? courses.data?.find((c) => c.id === grouping.id) ?? grouping : null} canManage={canManage} canEnroll={canEnroll} onClose={() => setGrouping(null)} onChanged={courses.reload} />
      <ConfirmDialog
        open={Boolean(archiving)}
        onClose={() => setArchiving(null)}
        onConfirm={confirmArchive}
        tone="danger"
        title={t('courses.archiveTitle', 'Archive this course?')}
        message={t('courses.archiveMessage', '{name} disappears from the lists and takes no new students. Its enrolments and history stay.', { name: archiving?.name })}
        confirmLabel={t('courses.archive', 'Archive')}
      />
    </>
  );
}

function CourseFormModal({ open, course, isAdmin, campuses, onClose, onSaved }) {
  const { t } = useI18n();
  const { user } = useAuth();
  const editing = Boolean(course);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const required = t('form.required', 'This field is required');
  const ownCampusIds = (user.branchIds ?? []).map(String);
  const campusOptions = campuses
    .filter((campus) => campus.active && (isAdmin || ownCampusIds.length === 0 || ownCampusIds.includes(String(campus.id))))
    .map((campus) => ({ value: String(campus.id), label: campus.name }));

  const form = useForm({ name: course?.name ?? '', branchId: '' }, (v) => ({ name: v.name.trim() ? '' : required }));
  const close = () => {
    if (!busy) onClose();
  };
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      if (!editing) {
        await courseApi.create({ name: v.name.trim(), branchId: v.branchId ? Number(v.branchId) : undefined });
        onSaved(true);
        return;
      }
      const changes = {};
      if (v.name.trim() !== course.name) changes.name = v.name.trim();
      if (v.branchId && Number(v.branchId) !== course.branchId) changes.branchId = Number(v.branchId);
      if (Object.keys(changes).length) await courseApi.patch(course.id, changes);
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
      title={editing ? t('courses.editTitle', 'Edit course') : t('courses.new', 'New course')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="course-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="course-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Input label={t('courses.name', 'Course')} required {...form.bind('name')} error={form.errors.name || failure?.fieldMessage?.('name')} />
        {campusOptions.length > 0 && (
          <Select
            label={t('classes.branch', 'Branch')}
            {...form.bind('branchId')}
            placeholder={editing && course.branchId ? t('classes.branchKeep', 'Keep the current branch') : t('classes.branchWhole', 'Whole school')}
            options={campusOptions}
            hint={editing && course.branchId ? t('courses.branchHint', 'A course can move to another branch, but not back to the whole school.') : undefined}
          />
        )}
      </form>
    </Modal>
  );
}
