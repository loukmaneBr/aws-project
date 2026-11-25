import { GraduationCap } from 'lucide-react';
import { StudentAcademics } from '@/components/people/StudentAcademics';
import { AsyncView } from '@/components/ui/AsyncView';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { PageHeader } from '@/components/ui/PageHeader';
import { PersonCell } from '@/components/ui/PersonCell';
import { useAuth } from '@/hooks/useAuth';
import { useFamilyChildren } from '@/hooks/useFamilyChildren';
import { useI18n } from '@/hooks/useI18n';

/**
 * A student's courses, from course-service: the courses they are enrolled in now. A student sees their own; a parent sees the child picked in the top bar (the children come from
 * user-service). The server lets exactly these people read this data — the student, or one of their guardians.
 */
export default function MyCoursesPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isParent = user.apiRole === 'PARENT';
  const children = useFamilyChildren();

  const block = (studentId, name) => (
    <Card key={studentId}>
      <div className="mb-4">
        <PersonCell name={name} />
      </div>
      <StudentAcademics studentId={studentId} />
    </Card>
  );

  return (
    <>
      <PageHeader
        title={t('myCourses.title', 'My courses')}
        description={isParent ? t('myCourses.parentHint', 'The courses of your children.') : t('myCourses.studentHint', 'The courses you are enrolled in.')}
      />
      {isParent ? (
        <AsyncView state={children} rows={2}>
          {(rows) =>
            rows.length === 0 ? (
              <Card>
                <EmptyState icon={GraduationCap} title={t('myCourses.noChildren', 'No children are linked to your account yet.')} />
              </Card>
            ) : (
              <div className="space-y-6">{rows.map((child) => block(child.studentId, child.name))}</div>
            )
          }
        </AsyncView>
      ) : (
        block(user.apiUserId, user.name)
      )}
    </>
  );
}
