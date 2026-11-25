import { enrollmentApi } from '@/api/enrollmentApi';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';

/**
 * What a student is doing academically, read-only: the courses they are enrolled in now. Class placements are gone with the old academic
 * structure (the backend has no classes or placements any more). It sits inside the person's edit form so the front desk and administrators
 * see it where they already look the student up.
 */
export function StudentAcademics({ studentId }) {
  const { t } = useI18n();
  const courses = useAsync((signal) => enrollmentApi.coursesOfStudent(studentId, { signal }), [studentId]);

  return (
    <fieldset className="space-y-5">
      <legend className="mb-3 text-sm font-semibold text-slate-900">{t('academics.title', 'Courses')}</legend>

      <div>
        <p className="mb-2 text-sm font-semibold text-slate-600">{t('academics.courses', 'Courses now')}</p>
        {courses.error ? (
          <p role="alert" className="text-sm text-danger-700 dark:text-danger-300">
            {courses.error.message}
          </p>
        ) : courses.data === null ? (
          <Skeleton className="h-10 w-full" />
        ) : courses.data.length === 0 ? (
          <p className="text-sm text-slate-500">{t('academics.noCourses', 'Not enrolled in any course.')}</p>
        ) : (
          <ul className="flex flex-wrap gap-2">
            {courses.data.map((course) => (
              <li key={course.id} className="rounded-full bg-slate-100 px-3 py-1 text-sm text-slate-800">
                {course.name}
              </li>
            ))}
          </ul>
        )}
      </div>
    </fieldset>
  );
}
