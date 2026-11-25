import { Building2, CalendarDays, ClipboardCheck, Layers, UserPlus } from 'lucide-react';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Skeleton } from '@/components/ui/Skeleton';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';
import { ICON_TONES } from '@/utils/tones';

/** What kind of record an entry is about → its icon and tone. */
const KINDS = {
  user: { icon: UserPlus, tone: 'primary' },
  class: { icon: Layers, tone: 'accent-1' },
  session: { icon: CalendarDays, tone: 'accent-3' },
  attendance: { icon: ClipboardCheck, tone: 'secondary' },
  organization: { icon: Building2, tone: 'accent-2' },
};

/**
 * The school's recent activity, from its audit trails (an `useAsync` state whose data is `[{ id, kind, text, at }]`, newest
 * first): who created, changed or archived what. The text is the server's own summary of the action.
 */
export function ActivityFeed({ state, className }) {
  const { t, relativeTime } = useI18n();

  return (
    <Card className={className}>
      <CardHeader title={t('dash.activity', 'Recent activity')} description={t('dash.activityHint', 'What happened across the school lately')} />
      {state.error ? (
        <ErrorState error={state.error} onRetry={state.reload} className="py-8" />
      ) : state.data === null || state.data === undefined ? (
        <div className="space-y-5" aria-busy="true">
          {Array.from({ length: 4 }, (_, index) => (
            <Skeleton key={index} className="h-11 w-full" />
          ))}
        </div>
      ) : state.data.length === 0 ? (
        <EmptyState title={t('dash.noActivity', 'No activity yet')} description={t('dash.noActivityHint', 'Actions taken in the school will appear here.')} className="py-8" />
      ) : (
        <ol className="relative space-y-5">
          <span className="absolute bottom-2 start-[1.375rem] top-2 w-px bg-slate-100" aria-hidden="true" />
          {state.data.map((entry) => {
            const kind = KINDS[entry.kind] ?? KINDS.user;
            return (
              <li key={entry.id} className="relative flex items-start gap-4">
                <span className={cn('relative z-10 grid h-11 w-11 shrink-0 place-items-center rounded-full ring-4 ring-surface', ICON_TONES[kind.tone])}>
                  <kind.icon className="h-5 w-5" aria-hidden="true" />
                </span>
                <div className="min-w-0 pt-1">
                  <p className="text-sm font-medium text-slate-800">{entry.text}</p>
                  <p className="mt-0.5 text-xs text-slate-500">{relativeTime(entry.at)}</p>
                </div>
              </li>
            );
          })}
        </ol>
      )}
    </Card>
  );
}
