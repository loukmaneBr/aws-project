import { cn } from '@/utils/cn';

export function Card({ as: Tag = 'div', className, padded = true, hover = false, ...props }) {
  return (
    <Tag
      className={cn(
        'rounded-xl border border-slate-100 bg-surface shadow-soft',
        padded && 'p-5 sm:p-6',
        hover && 'transition duration-300 hover:-translate-y-1 hover:shadow-soft-lg',
        className,
      )}
      {...props}
    />
  );
}

export function CardHeader({ title, description, action, className }) {
  return (
    <div className={cn('mb-5 flex flex-wrap items-start justify-between gap-3', className)}>
      <div className="min-w-0">
        <h2 className="text-base font-semibold text-slate-900">{title}</h2>
        {description && <p className="mt-0.5 text-sm text-slate-500">{description}</p>}
      </div>
      {action}
    </div>
  );
}
