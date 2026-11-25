import { useState } from 'react';
import { ClipboardCheck, LayoutGrid, Users } from 'lucide-react';
import { GroupRoster } from '@/components/enrollment/GroupRoster';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAuth } from '@/hooks/useAuth';
import { useGroups } from '@/hooks/useGroups';
import { useI18n } from '@/hooks/useI18n';
import { hasCapability } from '@/utils/permissions';

/**
 * Teacher: one card per group they teach (`GET /api/courses?mine=true`, then the groups of those courses that name them as teacher), with its enrolled
 * students and capacity; the roster opens from the card (`GET /api/groups/{groupId}/roster`, which the server allows a teacher for their own groups).
 * Grades are not part of this screen: nothing serves them yet.
 */
export default function MyClassesPage() {
  const { t, formatNumber } = useI18n();
  const { user } = useAuth();
  const groups = useGroups({ mine: true, teacherId: user.id });
  const [opened, setOpened] = useState(null);
  const list = (groups.data ?? []).filter((group) => group.status === 'ACTIVE');
  const current = opened ? list.find((group) => group.id === opened.id) ?? opened : null;

  return (
    <>
      <PageHeader title={t('myClasses.title', 'My classes')} description={t('myClasses.subtitleGroups', 'The groups you teach.')} />

      {groups.error ? (
        <ErrorState error={groups.error} onRetry={groups.reload} />
      ) : groups.data === null ? (
        <div className="grid gap-6 md:grid-cols-2 xl:grid-cols-3" aria-busy="true">
          {Array.from({ length: 3 }, (_, index) => (
            <Skeleton key={index} className="h-44 w-full" />
          ))}
        </div>
      ) : list.length === 0 ? (
        <Card>
          <EmptyState icon={LayoutGrid} title={t('myClasses.empty', 'No classes assigned yet')} />
        </Card>
      ) : (
        <ul className="grid gap-6 md:grid-cols-2 xl:grid-cols-3">
          {list.map((group) => (
            <li key={group.id}>
              <Card className="flex h-full flex-col">
                <div className="min-w-0">
                  <h2 className="truncate text-xl font-semibold text-slate-900">{group.name}</h2>
                  <p className="mt-1 truncate text-sm text-slate-500">{group.courseName}</p>
                </div>

                <dl className="mt-5 grid grid-cols-2 gap-3 text-center">
                  <div className="rounded-lg bg-surface-muted p-3">
                    <dd className="text-xl font-semibold text-slate-900">{formatNumber(group.enrolledCount)}</dd>
                    <dt className="text-xs text-slate-500">{t('classes.students', 'Students')}</dt>
                  </div>
                  <div className="rounded-lg bg-surface-muted p-3">
                    <dd className="text-xl font-semibold text-slate-900">{formatNumber(group.capacity)}</dd>
                    <dt className="text-xs text-slate-500">{t('classes.capacity', 'Capacity')}</dt>
                  </div>
                </dl>

                <div className="mt-auto flex flex-wrap gap-2 pt-6">
                  <Button variant="outline" size="sm" icon={Users} onClick={() => setOpened(group)}>
                    {t('classes.students', 'Students')}
                  </Button>
                  <Button variant="outline" size="sm" icon={ClipboardCheck} to="/app/attendance">
                    {t('nav.attendance', 'Attendance')}
                  </Button>
                </div>
              </Card>
            </li>
          ))}
        </ul>
      )}

      <Modal
        open={Boolean(current)}
        onClose={() => setOpened(null)}
        size="lg"
        title={t('groups.studentsOf', 'Students — {name}', { name: current ? `${current.courseName} · ${current.name}` : '' })}
      >
        {current && <GroupRoster key={current.id} bare groupId={current.id} canManage={hasCapability(user, 'MANAGE_ENROLLMENTS')} onChanged={groups.reload} />}
      </Modal>
    </>
  );
}
