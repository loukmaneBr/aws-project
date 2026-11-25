import { TrendingDown, TrendingUp } from 'lucide-react';
import { Card } from './Card';
import { cn } from '@/utils/cn';
import { ICON_TONES } from '@/utils/tones';

/**
 * KPI tile: a tinted icon tile in one brand accent, then label · value · optional delta.
 * `tone` is a brand tone (primary / secondary / accent-1 / accent-2 / accent-3).
 * Delta: growth is Lime, decline is the danger status colour (`invert` for metrics where down is good).
 * Long figures (currencies) stay on one line at a smaller size rather than wrapping mid-number.
 */
export function StatCard({ label, value, icon: Icon, tone = 'primary', trend, invert = false, caption, className }) {
  const hasTrend = typeof trend === 'number';
  const good = invert ? trend <= 0 : trend >= 0;
  const long = String(value).length > 9;
  return (
    <Card className={cn('flex flex-col', className)}>
      <div className="flex items-start justify-between gap-3">
        <p className="text-sm font-medium text-slate-600">{label}</p>
        {Icon && (
          <span className={cn('grid h-11 w-11 shrink-0 place-items-center rounded-xl', ICON_TONES[tone] ?? ICON_TONES.primary)}>
            <Icon className="h-5 w-5" aria-hidden="true" />
          </span>
        )}
      </div>
      <p className={cn('mt-2 font-display font-semibold text-slate-900', long ? 'whitespace-nowrap text-xl' : 'text-2xl sm:text-3xl')}>{value}</p>
      {(hasTrend || caption) && (
        <p className="mt-3 flex flex-wrap items-center gap-x-1.5 gap-y-1 text-xs text-slate-600">
          {hasTrend && (
            <span
              className={cn(
                'inline-flex items-center gap-1 rounded-full px-1.5 py-0.5 font-semibold',
                good ? 'bg-accent-2-100 text-accent-2-800 dark:bg-accent-2-500/15 dark:text-accent-2-200' : 'bg-danger-50 text-danger-700 dark:bg-danger-500/10 dark:text-danger-300',
              )}
            >
              {trend >= 0 ? <TrendingUp className="h-3.5 w-3.5" aria-hidden="true" /> : <TrendingDown className="h-3.5 w-3.5" aria-hidden="true" />}
              <span dir="ltr">{`${trend >= 0 ? '+' : '−'}${Math.abs(trend)}%`}</span>
            </span>
          )}
          {caption && <span>{caption}</span>}
        </p>
      )}
    </Card>
  );
}
