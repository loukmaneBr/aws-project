import { Inbox } from 'lucide-react';
import { cn } from '@/utils/cn';

const TILE = {
  primary: 'bg-primary-50 text-primary-600 dark:bg-primary-500/10 dark:text-primary-400',
  danger: 'bg-danger-50 text-danger-600 dark:bg-danger-500/10 dark:text-danger-300',
  neutral: 'bg-slate-100 text-slate-500',
};

export function EmptyState({ icon: Icon = Inbox, title, description, action, className, tone = 'primary' }) {
  return (
    <div className={cn('flex flex-col items-center justify-center px-6 py-14 text-center', className)}>
      <span className={cn('grid h-16 w-16 place-items-center rounded-2xl', TILE[tone] ?? TILE.primary)}>
        <Icon className="h-7 w-7" aria-hidden="true" />
      </span>
      <h3 className="mt-5 font-display text-lg font-semibold text-slate-900">{title}</h3>
      {description && <p className="mt-1.5 max-w-sm text-sm leading-relaxed text-slate-600">{description}</p>}
      {action && <div className="mt-5">{action}</div>}
    </div>
  );
}
