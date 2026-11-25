import { useMemo, useState } from 'react';
import { GraduationCap, LayoutGrid, Users } from 'lucide-react';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { courseApi } from '@/api/courseApi';
import { userAdminApi } from '@/api/userAdminApi';
import { CourseGroupsModal } from '@/components/enrollment/CourseGroupsModal';
import { GroupRoster } from '@/components/enrollment/GroupRoster';
import { Card } from '@/components/ui/Card';
import { DataTable } from '@/components/ui/DataTable';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useGroups } from '@/hooks/useGroups';
import { useI18n } from '@/hooks/useI18n';
import { hasCapability, isAdminLevel } from '@/utils/permissions';

const rows = (count) => (
  <div className="space-y-3" aria-busy="true">
    {Array.from({ length: count }, (_, index) => (
      <Skeleton key={index} className="h-14 w-full" />
    ))}
  </div>
);

/**
 * Enrollment: where students are put in a group of a course or taken out. Enrolling needs MANAGE_ENROLLMENTS — owners and administrators always have it,
 * anyone else only when it was granted. Students are enrolled in groups (`/api/groups/{groupId}/enrollments`), so the Groups tab lists every group with its
 * roster, and the Courses tab opens a course's groups.
 */
export default function EnrollmentPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const canEnroll = hasCapability(user, 'MANAGE_ENROLLMENTS');
  const [tab, setTab] = useState('groups');

  return (
    <>
      <PageHeader title={t('nav.enrollments', 'Enrollments')} description={t('enrollment.subtitle', 'Put students in a group or take them out.')} />
      {!canEnroll ? (
        <Card>
          <EmptyState icon={Users} title={t('enrollment.noAccess', 'You cannot manage enrollment')} description={t('enrollment.noAccessHint', 'Ask your school administrator to give you this permission.')} />
        </Card>
      ) : (
        <>
          <Tabs
            className="mb-4"
            label={t('nav.enrollments', 'Enrollments')}
            value={tab}
            onChange={setTab}
            tabs={[
              { id: 'groups', label: t('enrollment.groupsTab', 'Groups'), icon: LayoutGrid },
              { id: 'courses', label: t('enrollment.coursesTab', 'Courses'), icon: GraduationCap },
            ]}
          />
          {tab === 'groups' ? <GroupsPanel /> : <CoursesPanel />}
        </>
      )}
    </>
  );
}

// ------------------------------------------------------------------------------------------------------------ groups

/** Every group of the school's courses, to open its roster and fill it with students. */
function GroupsPanel() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isAdmin = isAdminLevel(user);
  const groups = useGroups();
  const teachers = useAsync((signal) => (isAdmin ? userAdminApi.search({ role: 'TEACHER', size: 200, sort: 'name,asc' }, { signal }) : Promise.resolve(null)), [isAdmin]);
  const [opened, setOpened] = useState(null);

  const active = useMemo(() => (groups.data ?? []).filter((group) => group.status === 'ACTIVE'), [groups.data]);
  const current = opened ? active.find((group) => group.id === opened.id) ?? opened : null;
  const teacherName = (id) => teachers.data?.content?.find((teacher) => teacher.id === id)?.name ?? (id === user.id ? user.name : t('reports.teacherNumber', 'Teacher #{id}', { id }));
  const canSeeRoster = (group) => isAdmin || group.teacherId === user.id;

  const columns = [
    { key: 'name', header: t('groups.name', 'Group'), render: (row) => <span className="font-semibold text-slate-900">{row.name}</span> },
    { key: 'course', header: t('courses.name', 'Course'), render: (row) => row.courseName },
    { key: 'teacher', header: t('classes.teacher', 'Teacher'), render: (row) => teacherName(row.teacherId) },
    { key: 'enrolled', header: t('courses.enrolled', 'Enrolled'), render: (row) => `${row.enrolledCount} / ${row.capacity}` },
  ];

  return (
    <>
      {groups.error ? (
        <ErrorState error={groups.error} onRetry={groups.reload} />
      ) : groups.data === null ? (
        rows(3)
      ) : (
        <DataTable
          caption={t('enrollment.groupsTab', 'Groups')}
          columns={columns}
          data={active}
          onRowClick={(row) => setOpened(row)}
          emptyIcon={LayoutGrid}
          emptyTitle={t('enrollment.noGroups', 'No groups yet')}
          emptyDescription={t('enrollment.noGroupsHint', 'Add a group to a course first, then enrol students in it.')}
          rowActions={(row) => [{ label: t('enrollment.manage', 'Students'), icon: Users, onClick: () => setOpened(row) }]}
        />
      )}
      <Modal
        open={Boolean(current)}
        onClose={() => setOpened(null)}
        size="lg"
        title={t('groups.studentsOf', 'Students — {name}', { name: current ? `${current.courseName} · ${current.name}` : '' })}
      >
        {current && <GroupRoster key={current.id} bare groupId={current.id} canManage canRead={canSeeRoster(current)} onChanged={groups.reload} />}
      </Modal>
    </>
  );
}

// ------------------------------------------------------------------------------------------------------------ courses

/** The school's courses, to open their groups. */
function CoursesPanel() {
  const { t } = useI18n();
  const { user } = useAuth();
  const courses = useAsync((signal) => courseApi.list({ signal }), []);
  const campuses = useAsync((signal) => tenantOrganizationApi.branches({ signal }), []);
  const [opened, setOpened] = useState(null);

  const active = useMemo(() => (courses.data ?? []).filter((course) => course.status === 'ACTIVE'), [courses.data]);
  const campusName = (id) => (id ? (campuses.data ?? []).find((campus) => campus.id === id)?.name ?? `#${id}` : t('classes.branchWhole', 'Whole school'));
  const showCampus = (campuses.data ?? []).length > 1;

  const columns = [
    { key: 'name', header: t('courses.name', 'Course'), render: (row) => <span className="font-semibold text-slate-900">{row.name}</span> },
    ...(showCampus ? [{ key: 'campus', header: t('classes.branch', 'Branch'), render: (row) => campusName(row.branchId) }] : []),
    { key: 'enrolled', header: t('courses.enrolled', 'Enrolled'), render: (row) => row.enrolledCount },
  ];

  return (
    <>
      {courses.error ? (
        <ErrorState error={courses.error} onRetry={courses.reload} />
      ) : courses.data === null ? (
        rows(3)
      ) : (
        <DataTable
          caption={t('enrollment.coursesTab', 'Courses')}
          columns={columns}
          data={active}
          onRowClick={(row) => setOpened(row)}
          emptyIcon={GraduationCap}
          emptyTitle={t('enrollment.noCourses', 'No courses yet')}
          emptyDescription={t('enrollment.noCoursesHint', 'Add a course first, then add groups and enrol students in them.')}
          rowActions={(row) => [{ label: t('groups.title', 'Groups'), icon: LayoutGrid, onClick: () => setOpened(row) }]}
        />
      )}
      <CourseGroupsModal
        key={`groups-${opened?.id ?? 'none'}`}
        course={opened ? (courses.data ?? []).find((course) => course.id === opened.id) ?? opened : null}
        canManage={hasCapability(user, 'MANAGE_COURSES')}
        canEnroll
        onClose={() => setOpened(null)}
        onChanged={courses.reload}
      />
    </>
  );
}
