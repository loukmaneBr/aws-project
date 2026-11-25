import { StatCard } from '@/components/ui/StatCard';
import { Skeleton } from '@/components/ui/Skeleton';
import { useI18n } from '@/hooks/useI18n';

/**
 * A dashboard figure that comes from one API call (a `useAsync` state). It never shows a number it does not have: while the call
 * is loading it is a placeholder, and when it failed it shows a dash with "Could not load · Try again" — a zero is only ever
 * what the server (or a calculation on what it sent) really said. `children(data)` returns the StatCard props for the loaded data.
 */
export function LiveStat({ state, label, icon, tone, children }) {
  const { t } = useI18n();
  if (state.error) {
    return (
      <StatCard
        label={label}
        icon={icon}
        tone={tone}
        value="—"
        caption={
          <>
            {t('dash.loadFailed', 'Could not load')} ·{' '}
            <button type="button" onClick={state.reload} className="font-semibold text-primary-700 hover:underline dark:text-primary-300">
              {t('common.retry', 'Try again')}
            </button>
          </>
        }
      />
    );
  }
  if (state.data === null || state.data === undefined) return <Skeleton className="h-36 w-full rounded-xl" />;
  return <StatCard label={label} icon={icon} tone={tone} {...children(state.data)} />;
}
