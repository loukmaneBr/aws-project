import { useState } from 'react';
import { CheckCheck, ShieldCheck } from 'lucide-react';
import { unentitledAttendanceApi } from '@/api/unentitledAttendanceApi';
import { sessionApi } from '@/api/sessionApi';
import { unique, useCourseNames, useUserNames } from '@/components/plans/lookups';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ConfirmDialog } from '@/components/ui/Modal';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

/**
 * "To handle": a student was marked PRESENT in a session no plan could cover, so no session was deducted from anything.
 * Someone has to decide what that lesson was — bill it as a drop-in, give the student a plan, or correct the mark. Marking
 * an item handled only takes it off this list; it changes nothing else, so do the billing or the correction first.
 * Owners and administrators only.
 */
export function UnentitledTab({ onChanged }) {
  const { t, formatDate } = useI18n();
  const toast = useToast();
  const queue = useAsync((signal) => unentitledAttendanceApi.queue({ signal }), []);
  const rows = queue.data ?? [];
  const [resolving, setResolving] = useState(null);

  const sessions = useAsync(
    async (signal) => {
      const ids = unique(rows.map((row) => row.sessionId));
      return new Map((await Promise.all(ids.map((id) => sessionApi.get(id, { signal }).then((session) => [id, session], () => null)))).filter(Boolean));
    },
    [rows.map((row) => row.sessionId).join(',')],
  );
  const userNames = useUserNames(rows.map((row) => row.studentId));
  const courseNames = useCourseNames(rows.map((row) => row.courseId));
  const reasons = { NO_PLAN: t('unentitled.noPlan', 'The student had no plan for this course') };

  const resolve = async () => {
    const item = resolving;
    setResolving(null);
    try {
      await unentitledAttendanceApi.resolve(item.id);
      toast.success(t('unentitled.resolved', 'Marked as handled.'));
      queue.reload();
      onChanged?.();
    } catch (failure) {
      toast.error(t('planRequests.failed', 'That could not be done.'), failure.message);
    }
  };

  return (
    <>
      <p className="mb-4 max-w-3xl text-sm text-slate-600">
        {t('unentitled.hint', 'A student was marked present in a session no plan could cover, so nothing was deducted. Bill it, give them a plan, or correct the mark — then mark it handled.')}
      </p>
      <AsyncView state={queue}>
        {(list) =>
          list.length === 0 ? (
            <Card>
              <EmptyState icon={ShieldCheck} title={t('unentitled.empty', 'Nothing to handle')} description={t('unentitled.emptyHint', 'Every present mark so far was covered by a plan.')} />
            </Card>
          ) : (
            <ul className="space-y-3">
              {list.map((item) => {
                const session = sessions.data?.get(item.sessionId);
                return (
                  <li key={item.id}>
                    <Card>
                      <div className="flex flex-wrap items-start justify-between gap-3">
                        <div className="min-w-0">
                          <p className="font-medium text-slate-900">{userNames.data?.get(item.studentId) ?? `#${item.studentId}`}</p>
                          <p className="text-sm text-slate-600">
                            {courseNames.data?.get(item.courseId) ?? t('timetable.unknownCourse', 'Course #{id}', { id: item.courseId })}
                            {session && ` · ${formatDate(session.startTime, { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })}`}
                          </p>
                          <p className="mt-1 flex flex-wrap items-center gap-2 text-xs text-slate-500">
                            <Badge tone="warning">{reasons[item.reason] ?? item.reason}</Badge>
                            <span>{t('unentitled.flagged', 'Flagged {date}', { date: formatDate(item.flaggedAt, { day: 'numeric', month: 'short', year: 'numeric' }) })}</span>
                          </p>
                        </div>
                        <Button size="sm" variant="outline" icon={CheckCheck} onClick={() => setResolving(item)}>
                          {t('unentitled.markHandled', 'Mark handled')}
                        </Button>
                      </div>
                    </Card>
                  </li>
                );
              })}
            </ul>
          )
        }
      </AsyncView>
      <ConfirmDialog
        open={Boolean(resolving)}
        onClose={() => setResolving(null)}
        tone="primary"
        title={t('unentitled.resolveTitle', 'Mark this as handled?')}
        message={t('unentitled.resolveMessage', 'It leaves this list. Nothing is billed or corrected by doing this.')}
        confirmLabel={t('unentitled.markHandled', 'Mark handled')}
        onConfirm={resolve}
      />
    </>
  );
}
