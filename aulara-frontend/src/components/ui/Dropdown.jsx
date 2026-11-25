import { useCallback, useRef, useState } from 'react';
import { useClickOutside } from '@/hooks/useClickOutside';
import { cn } from '@/utils/cn';

/**
 * Button + popover. `children` may be a function receiving { close }.
 * Closes on outside click and Escape.
 */
export function Dropdown({ trigger, children, align = 'end', label, buttonClassName, panelClassName, className }) {
  const [open, setOpen] = useState(false);
  const ref = useRef(null);
  const close = useCallback(() => setOpen(false), []);
  useClickOutside(ref, close, open);

  return (
    <div ref={ref} className={cn('relative', className)}>
      <button
        type="button"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={label}
        onClick={() => setOpen((value) => !value)}
        className={buttonClassName}
      >
        {typeof trigger === 'function' ? trigger({ open }) : trigger}
      </button>
      {open && (
        <div
          role="menu"
          className={cn(
            'absolute z-40 mt-2 min-w-[12rem] animate-scale-in rounded-xl border border-slate-100 bg-surface p-1.5 shadow-soft-lg',
            align === 'end' ? 'end-0 origin-top-right rtl:origin-top-left' : 'start-0 origin-top-left rtl:origin-top-right',
            panelClassName,
          )}
        >
          {typeof children === 'function' ? children({ close }) : children}
        </div>
      )}
    </div>
  );
}

export function MenuItem({ icon: Icon, children, onClick, active, tone = 'default', className }) {
  return (
    <button
      type="button"
      role="menuitem"
      onClick={onClick}
      className={cn(
        'flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-start text-sm transition',
        tone === 'danger' ? 'text-danger-700 hover:bg-danger-50 dark:text-danger-300 dark:hover:bg-danger-500/10' : active ? 'bg-primary-50 font-medium text-primary-800 dark:bg-primary-500/10 dark:text-primary-200' : 'text-slate-700 hover:bg-slate-50',
        className,
      )}
    >
      {Icon && <Icon className="h-4 w-4 shrink-0 text-slate-400" aria-hidden="true" />}
      <span className="min-w-0 flex-1 truncate">{children}</span>
    </button>
  );
}
