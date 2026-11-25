import { useId, useRef } from 'react';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';

/**
 * Accessible tabs (roving focus, arrow keys — mirrored in RTL).
 * tabs: [{ id, label, icon?, count? }]. Use <TabPanel> for the content.
 */
export function Tabs({ tabs, value, onChange, variant = 'underline', label, className }) {
  const { isRTL } = useI18n();
  const groupId = useId();
  const refs = useRef({});

  const move = (index) => {
    const next = tabs[(index + tabs.length) % tabs.length];
    onChange(next.id);
    refs.current[next.id]?.focus();
  };

  const onKeyDown = (event, index) => {
    const forward = isRTL ? 'ArrowLeft' : 'ArrowRight';
    const backward = isRTL ? 'ArrowRight' : 'ArrowLeft';
    if (event.key === forward) move(index + 1);
    else if (event.key === backward) move(index - 1);
    else if (event.key === 'Home') move(0);
    else if (event.key === 'End') move(tabs.length - 1);
    else return;
    event.preventDefault();
  };

  const pills = variant === 'pills';
  return (
    <div
      role="tablist"
      aria-label={label}
      className={cn(
        pills
          ? 'inline-flex max-w-full gap-1 overflow-x-auto overflow-y-hidden rounded-lg bg-slate-100 p-1'
          : 'flex gap-1 overflow-x-auto overflow-y-hidden border-b border-slate-200',
        className,
      )}
    >
      {tabs.map((tab, index) => {
        const active = tab.id === value;
        const Icon = tab.icon;
        return (
          <button
            key={tab.id}
            ref={(node) => (refs.current[tab.id] = node)}
            type="button"
            role="tab"
            id={`${groupId}-tab-${tab.id}`}
            aria-selected={active}
            tabIndex={active ? 0 : -1}
            onClick={() => onChange(tab.id)}
            onKeyDown={(event) => onKeyDown(event, index)}
            className={cn(
              'inline-flex shrink-0 items-center gap-2 whitespace-nowrap text-sm font-medium transition focus-visible:ring-2 focus-visible:ring-primary-500',
              pills
                ? cn('rounded-md px-3.5 py-1.5', active ? 'bg-surface text-primary-700 shadow-sm dark:text-primary-300' : 'text-slate-600 hover:text-slate-900')
                : cn(
                    '-mb-px border-b-2 px-4 py-3',
                    active ? 'border-primary-500 text-primary-700 dark:text-primary-300' : 'border-transparent text-slate-500 hover:border-slate-300 hover:text-slate-800',
                  ),
            )}
          >
            {Icon && <Icon className="h-4 w-4" aria-hidden="true" />}
            {tab.label}
            {tab.count !== undefined && (
              <span className={cn('rounded-full px-2 py-0.5 text-xs', active ? 'bg-primary-100 text-primary-800 dark:bg-primary-500/15 dark:text-primary-200' : 'bg-slate-100 text-slate-600')}>
                {tab.count}
              </span>
            )}
          </button>
        );
      })}
    </div>
  );
}

/** Content region for a tab: renders only while `id` is the active tab value. */
export function TabPanel({ id, value, children, className }) {
  if (id !== value) return null;
  return (
    <div role="tabpanel" className={className}>
      {children}
    </div>
  );
}
