import { useEffect, useMemo } from 'react';
import { CalendarCheck, CalendarX, Clock, ListChecks } from 'lucide-react';
import { sessionApi } from '@/api/sessionApi';
import { attendanceApi } from '@/api/attendanceApi';
import { courseApi } from '@/api/courseApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { PageHeader } from '@/components/ui/PageHeader';
import { PersonCell } from '@/components/ui/PersonCell';
import { StatCard } from '@/components/ui/StatCard';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useFamilyChildren } from '@/hooks/useFamilyChildren';
import { useI18n } from '@/hooks/useI18n';

const STATUS_TONE = { PRESENT: 'success', ABSENT: 'danger', LATE: 'warning' };
const HISTORY_LENGTH = 15;

/**
 * A student's real attendance, from session-service: the totals and rate over every session a teacher has marked, and the
 * most recent sessions with how each was marked. A student sees their own; a parent sees the child picked in the top bar. The server
 * lets exactly the student or one of their guardians read it (a corrected mark shows its corrected status).
 */
export default function MyAttendancePage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isParent = user.apiRole === 'PARENT';
  const children = useFamilyChildren();

  return (
    <>
      <PageHeader
        title={t('myAttendance.title', 'Attendance')}
        description={
          isParent
            ? t('myAttendance.parentHint', "Your children's attendance as recorded by their teachers.")
            : t('myAttendance.studentHint', 'Your attendance as recorded by your teachers.')
        }
      />
      {isParent ? (
        <AsyncView state={children} rows={2}>
          {(rows) =>
            rows.length === 0 ? (
              <Card>
                <EmptyState icon={CalendarCheck} title={t('myCourses.noChildren', 'No children are linked to your account yet.')} />
              </Card>
            ) : (
              <div className="space-y-8">
                {rows.map((child) => (
                  <section key={child.studentId} aria-label={child.name} className="space-y-4">
                    <PersonCell name={child.name} />
                    <AttendanceBlock studentId={child.studentId} />
                  </section>
                ))}
              </div>
            )
          }
        </AsyncView>
      ) : (
        <AttendanceBlock studentId={user.apiUserId} />
      )}
    </>
  );
}

function AttendanceBlock({ studentId }) {
  const { t, formatDate, formatNumber, formatPercent } = useI18n();
  const labels = { PRESENT: t('status.present', 'Present'), ABSENT: t('status.absent', 'Absent'), LATE: t('status.late', 'Late') };

  const summary = useAsync((signal) => attendanceApi.summary(studentId, { signal }), [studentId]);
  // The history rows carry only a session id and a status, so the latest few are joined to their session (when) and course (what).
  const raw = useAsync((signal) => attendanceApi.history(studentId, { signal }), [studentId]);
  // When the tab comes back into view the totals and the list are read again in full. The `updatedAfter` read (`attendanceApi.history`) is not used for this:
  // the server does not move a record's `updatedAt` when a correction is appended, so a corrected mark would never be in that delta (docs/DEFERRED.md, D28).
  useEffect(() => {
    const refresh = () => {
      if (document.visibilityState !== 'visible') return;
      raw.reload();
      summary.reload();
    };
    document.addEventListener('visibilitychange', refresh);
    return () => document.removeEventListener('visibilitychange', refresh);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [studentId]);
  const all = raw.data;
  const latest = useMemo(() => (all ? [...all].sort((a, b) => b.markedAt.localeCompare(a.markedAt)).slice(0, HISTORY_LENGTH) : null), [all]);
  const detail = useAsync(
    async (signal) => {
      if (!latest) return null;
      const sessions = await Promise.all(latest.map((row) => sessionApi.get(row.sessionId, { signal }).catch(() => null)));
      const courseIds = [...new Set(sessions.filter(Boolean).map((session) => session.courseId))];
      const courses = new Map(
        (await Promise.all(courseIds.map((id) => courseApi.get(id, { signal }).catch(() => null)))).filter(Boolean).map((course) => [course.id, course]),
      );
      return latest
        .map((row, index) => ({ ...row, session: sessions[index], course: courses.get(sessions[index]?.courseId) }))
        .sort((a, b) => (b.session?.startTime ?? b.markedAt).localeCompare(a.session?.startTime ?? a.markedAt));
    },
    [latest?.map((row) => `${row.sessionId}:${row.status}`).join(',')],
  );
  const history = raw.error ? raw : { ...detail, reload: raw.reload };

  return (
    <>
      <AsyncView state={summary} rows={1} rowClassName="h-28 w-full">
        {(data) => (
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <StatCard
              label={t('myAttendance.rate', 'Attendance rate')}
              value={data.totalMarked ? formatPercent(data.attendanceRate * 100, 1) : '—'}
              icon={CalendarCheck}
              tone="accent-2"
              caption={t('myAttendance.allRecorded', '{count} session(s) marked', { count: formatNumber(data.totalMarked) })}
            />
            <StatCard label={labels.PRESENT} value={formatNumber(data.present)} icon={ListChecks} />
            <StatCard label={labels.ABSENT} value={formatNumber(data.absent)} icon={CalendarX} tone="accent-3" />
            <StatCard label={labels.LATE} value={formatNumber(data.late)} icon={Clock} tone="accent-1" />
          </div>
        )}
      </AsyncView>

      <Card>
        <CardHeader title={t('myAttendance.recent', 'Recent sessions')} description={t('myAttendance.recentHint', 'The latest sessions your teachers have marked.')} />
        <AsyncView state={history} rows={3} rowClassName="h-12 w-full">
          {(rows) =>
            rows.length === 0 ? (
              <EmptyState icon={CalendarCheck} title={t('myAttendance.noRecord', 'No record')} description={t('myAttendance.noRecordHint', 'Nothing has been marked yet.')} />
            ) : (
              <ul className="divide-y divide-slate-100">
                {rows.map((row) => (
                  <li key={row.sessionId} className="flex flex-wrap items-center justify-between gap-3 py-3">
                    <div className="min-w-0">
                      <p className="truncate font-medium text-slate-900">{row.course?.name ?? t('timetable.unknownCourse', 'Course #{id}', { id: row.session?.courseId ?? row.sessionId })}</p>
                      <p className="text-sm text-slate-500" dir="ltr">
                        {row.session ? formatDate(row.session.startTime, { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : formatDate(row.markedAt, { day: 'numeric', month: 'short' })}
                      </p>
                    </div>
                    <Badge tone={STATUS_TONE[row.status] ?? 'neutral'} dot>
                      {labels[row.status] ?? row.status}
                    </Badge>
                  </li>
                ))}
              </ul>
            )
          }
        </AsyncView>
      </Card>
    </>
  );
}
