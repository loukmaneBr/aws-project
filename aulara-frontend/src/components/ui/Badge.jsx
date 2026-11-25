import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';
import { STATUS_TONE } from '@/utils/tones';

/** Brand tones use a 100 tint + 800 text (AA on every palette); status tones use 50 + 800. */
const TONES = {
  primary: 'bg-primary-100 text-primary-800 ring-primary-200 dark:bg-primary-500/15 dark:text-primary-200 dark:ring-primary-500/30',
  secondary: 'bg-secondary-100 text-secondary-800 ring-secondary-200 dark:bg-secondary-500/15 dark:text-secondary-200 dark:ring-secondary-500/30',
  'accent-1': 'bg-accent-1-100 text-accent-1-800 ring-accent-1-200 dark:bg-accent-1-500/15 dark:text-accent-1-200 dark:ring-accent-1-500/30',
  'accent-2': 'bg-accent-2-100 text-accent-2-800 ring-accent-2-300 dark:bg-accent-2-500/15 dark:text-accent-2-200 dark:ring-accent-2-500/40',
  'accent-3': 'bg-accent-3-100 text-accent-3-800 ring-accent-3-200 dark:bg-accent-3-500/15 dark:text-accent-3-200 dark:ring-accent-3-500/30',
  success: 'bg-success-50 text-success-800 ring-success-200 dark:bg-success-500/10 dark:text-success-200 dark:ring-success-500/30',
  warning: 'bg-warning-50 text-warning-800 ring-warning-200 dark:bg-warning-500/10 dark:text-warning-200 dark:ring-warning-500/30',
  danger: 'bg-danger-50 text-danger-800 ring-danger-200 dark:bg-danger-500/10 dark:text-danger-200 dark:ring-danger-500/30',
  info: 'bg-info-50 text-info-800 ring-info-200 dark:bg-info-500/10 dark:text-info-200 dark:ring-info-500/30',
  neutral: 'bg-slate-100 text-slate-700 ring-slate-200',
};

const DOTS = {
  primary: 'bg-primary-500',
  secondary: 'bg-secondary-500',
  'accent-1': 'bg-accent-1-500',
  'accent-2': 'bg-accent-2-600',
  'accent-3': 'bg-accent-3-500',
  success: 'bg-success-500',
  warning: 'bg-warning-500',
  danger: 'bg-danger-500',
  info: 'bg-info-500',
  neutral: 'bg-slate-400',
};

export function Badge({ tone = 'neutral', dot = false, icon: Icon, className, children }) {
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset',
        TONES[tone],
        className,
      )}
    >
      {dot && <span className={cn('h-1.5 w-1.5 rounded-full', DOTS[tone])} aria-hidden="true" />}
      {Icon && <Icon className="h-3 w-3" aria-hidden="true" />}
      {children}
    </span>
  );
}

export const statusLabels = (t) => ({
  active: t('status.active', 'Active'),
  inactive: t('status.inactive', 'Inactive'),
  trial: t('status.trial', 'Trial'),
  suspended: t('status.suspended', 'Suspended'),
  paid: t('status.paid', 'Paid'),
  pending: t('status.pending', 'Pending'),
  overdue: t('status.overdue', 'Overdue'),
  present: t('status.present', 'Present'),
  absent: t('status.absent', 'Absent'),
  late: t('status.late', 'Late'),
  excused: t('status.excused', 'Excused'),
  open: t('status.open', 'Open'),
  closed: t('status.closed', 'Closed'),
  on_leave: t('status.on_leave', 'On leave'),
});

/** Status pill: colour + dot + text label, so state never relies on colour alone. */
export function StatusBadge({ status, children }) {
  const { t } = useI18n();
  return (
    <Badge tone={STATUS_TONE[status] ?? 'neutral'} dot>
      {children ?? statusLabels(t)[status] ?? status}
    </Badge>
  );
}
