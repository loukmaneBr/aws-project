import { cn } from '@/utils/cn';

/**
 * Progress uses Lime by default (positive / growth). The track is a lighter step of the same hue, so state reads
 * across the whole bar; the fill uses a deeper step so it stays visible against the track.
 */
const FILLS = {
  primary: 'bg-primary-500',
  lime: 'bg-accent-2-600',
  success: 'bg-success-500',
  warning: 'bg-warning-500',
  danger: 'bg-danger-500',
};
const TRACKS = {
  primary: 'bg-primary-100 dark:bg-primary-500/15',
  lime: 'bg-accent-2-100 dark:bg-accent-2-500/15',
  success: 'bg-success-100 dark:bg-success-500/15',
  warning: 'bg-warning-100 dark:bg-warning-500/15',
  danger: 'bg-danger-100 dark:bg-danger-500/15',
};

export function ProgressBar({ value, max = 100, tone = 'lime', label, className }) {
  const percent = Math.min(100, Math.max(0, (value / max) * 100));
  return (
    <div
      role="progressbar"
      aria-valuenow={Math.round(percent)}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-label={label}
      className={cn('h-2 w-full overflow-hidden rounded-full', TRACKS[tone])}
    >
      <div className={cn('h-full rounded-full transition-[width] duration-500', FILLS[tone])} style={{ width: `${percent}%` }} />
    </div>
  );
}
