import { Check, ChevronsUpDown } from 'lucide-react';
import { Avatar } from '@/components/ui/Avatar';
import { Dropdown } from '@/components/ui/Dropdown';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';
import { cn } from '@/utils/cn';

/** Parents only: choose which of their children (the ones linked to the account) the schedule, courses, plans, attendance, payments and grades pages show. */
export function ChildSwitcher({ className }) {
  const { t } = useI18n();
  const { children, activeChild, selectChild } = useTenant();
  if (!activeChild) return null;

  return (
    <Dropdown
      align="start"
      label={t('topbar.switchChild', 'Switch child')}
      className={className}
      buttonClassName="flex h-10 w-full max-w-[14rem] items-center gap-2.5 rounded-lg border border-slate-200 bg-surface px-3 text-sm font-medium text-slate-700 shadow-sm transition hover:border-slate-300 hover:bg-slate-50"
      panelClassName="w-64"
      trigger={
        <>
          <Avatar name={activeChild.name} size="xs" />
          <span className="min-w-0 flex-1 truncate text-start">{activeChild.name}</span>
          {children.length > 1 && <ChevronsUpDown className="h-4 w-4 shrink-0 text-slate-500" aria-hidden="true" />}
        </>
      }
    >
      {({ close }) => (
        <div role="none">
          <p className="px-3 pb-1 pt-2 text-sm font-semibold text-slate-600">{t('topbar.myChildren', 'My children')}</p>
          {children.map((child) => (
            <button
              key={child.id}
              type="button"
              role="menuitemradio"
              aria-checked={child.id === activeChild.id}
              onClick={() => {
                selectChild(child.id);
                close();
              }}
              className={cn('flex w-full items-center gap-3 rounded-lg px-3 py-2 text-sm transition', child.id === activeChild.id ? 'bg-primary-50 dark:bg-primary-500/10' : 'hover:bg-slate-50')}
            >
              <Avatar name={child.name} size="sm" />
              <span className="min-w-0 flex-1 truncate text-start font-medium text-slate-900">{child.name}</span>
              {child.id === activeChild.id && <Check className="h-4 w-4 text-primary-600 dark:text-primary-400" aria-hidden="true" />}
            </button>
          ))}
        </div>
      )}
    </Dropdown>
  );
}
