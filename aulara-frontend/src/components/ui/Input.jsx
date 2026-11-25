import { forwardRef, useId } from 'react';
import { ChevronDown, CircleAlert, Search } from 'lucide-react';
import { cn } from '@/utils/cn';

const CONTROL =
  'block w-full rounded-lg border border-slate-300 bg-surface px-3.5 py-2.5 text-sm text-slate-900 shadow-sm transition placeholder:text-slate-500 focus:border-primary-500 focus:outline-none focus:ring-2 focus:ring-primary-500/30 disabled:cursor-not-allowed disabled:bg-slate-50 disabled:text-slate-500';
const CONTROL_ERROR = 'border-danger-400 focus:border-danger-500 focus:ring-danger-500/30';

/** Label + control + hint/error wrapper. Wires aria-describedby / aria-invalid through `describedBy`. */
export function Field({ label, htmlFor, error, hint, required, children, className }) {
  return (
    <div className={className}>
      {label && (
        <label htmlFor={htmlFor} className="mb-1.5 block text-sm font-medium text-slate-700">
          {label}
          {required && (
            <span className="ms-0.5 text-danger-600 dark:text-danger-400" aria-hidden="true">
              *
            </span>
          )}
        </label>
      )}
      {children}
      {hint && !error && (
        <p id={`${htmlFor}-hint`} className="mt-1.5 text-xs text-slate-500">
          {hint}
        </p>
      )}
      {error && (
        <p id={`${htmlFor}-error`} role="alert" className="mt-1.5 flex items-center gap-1 text-xs font-medium text-danger-700 dark:text-danger-300">
          <CircleAlert className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          {error}
        </p>
      )}
    </div>
  );
}

const describe = (id, error, hint) => (error ? `${id}-error` : hint ? `${id}-hint` : undefined);

export const Input = forwardRef(function Input(
  { label, error, hint, icon: Icon, endAdornment, required, className, wrapperClassName, id, ...props },
  ref,
) {
  const autoId = useId();
  const inputId = id ?? autoId;
  return (
    <Field label={label} htmlFor={inputId} error={error} hint={hint} required={required} className={wrapperClassName}>
      <div className="relative">
        {Icon && <Icon className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />}
        <input
          ref={ref}
          id={inputId}
          aria-required={required || undefined}
          aria-invalid={error ? true : undefined}
          aria-describedby={describe(inputId, error, hint)}
          className={cn(CONTROL, error && CONTROL_ERROR, Icon && 'ps-10', endAdornment && 'pe-11', className)}
          {...props}
        />
        {endAdornment && <div className="absolute end-1.5 top-1/2 -translate-y-1/2">{endAdornment}</div>}
      </div>
    </Field>
  );
});

export const Select = forwardRef(function Select(
  { label, error, hint, required, options, placeholder, className, wrapperClassName, id, children, ...props },
  ref,
) {
  const autoId = useId();
  const selectId = id ?? autoId;
  return (
    <Field label={label} htmlFor={selectId} error={error} hint={hint} required={required} className={wrapperClassName}>
      <div className="relative">
        <select
          ref={ref}
          id={selectId}
          aria-required={required || undefined}
          aria-invalid={error ? true : undefined}
          aria-describedby={describe(selectId, error, hint)}
          className={cn(CONTROL, 'appearance-none pe-10', error && CONTROL_ERROR, className)}
          {...props}
        >
          {placeholder !== undefined && <option value="">{placeholder}</option>}
          {options?.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
          {children}
        </select>
        <ChevronDown className="pointer-events-none absolute end-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
      </div>
    </Field>
  );
});

export const Textarea = forwardRef(function Textarea(
  { label, error, hint, required, rows = 4, className, wrapperClassName, id, ...props },
  ref,
) {
  const autoId = useId();
  const areaId = id ?? autoId;
  return (
    <Field label={label} htmlFor={areaId} error={error} hint={hint} required={required} className={wrapperClassName}>
      <textarea
        ref={ref}
        id={areaId}
        rows={rows}
        aria-required={required || undefined}
        aria-invalid={error ? true : undefined}
        aria-describedby={describe(areaId, error, hint)}
        className={cn(CONTROL, 'resize-y', error && CONTROL_ERROR, className)}
        {...props}
      />
    </Field>
  );
});

export function SearchInput({ value, onChange, placeholder, label, className }) {
  const id = useId();
  return (
    <div className={cn('relative', className)}>
      <label htmlFor={id} className="sr-only">
        {label ?? placeholder}
      </label>
      <Search className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
      <input
        id={id}
        type="search"
        value={value}
        onChange={onChange}
        placeholder={placeholder}
        className={cn(CONTROL, 'ps-10')}
      />
    </div>
  );
}

export const Checkbox = forwardRef(function Checkbox({ label, className, id, ...props }, ref) {
  const autoId = useId();
  const checkId = id ?? autoId;
  return (
    <label htmlFor={checkId} className={cn('inline-flex cursor-pointer items-center gap-2.5 text-sm text-slate-700', className)}>
      <input ref={ref} id={checkId} type="checkbox" className="h-4 w-4 cursor-pointer rounded border-slate-300 accent-primary-500" {...props} />
      {label}
    </label>
  );
});

/** Accessible on/off switch. */
export function Switch({ checked, onChange, label, disabled, className }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={cn(
        'relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition focus-visible:ring-2 focus-visible:ring-primary-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50',
        checked ? 'bg-primary-500' : 'bg-slate-300',
        className,
      )}
    >
      <span
        className={cn(
          'inline-block h-5 w-5 rounded-full bg-white shadow transition-transform',
          checked ? 'translate-x-[22px] rtl:-translate-x-[22px]' : 'translate-x-0.5 rtl:-translate-x-0.5',
        )}
      />
    </button>
  );
}

/** Multi-select as a wrapped group of checkboxes. `value` is an array of option values. */
export function CheckboxGroup({ label, options, value = [], onChange, error }) {
  const groupId = useId();
  const toggle = (optionValue) =>
    onChange(value.includes(optionValue) ? value.filter((v) => v !== optionValue) : [...value, optionValue]);
  return (
    <Field label={label} htmlFor={groupId} error={error}>
      <div
        id={groupId}
        role="group"
        aria-label={label}
        className="grid max-h-44 gap-2 overflow-y-auto rounded-lg border border-slate-200 bg-surface p-3 sm:grid-cols-2"
      >
        {options.map((option) => (
          <Checkbox key={option.value} label={option.label} checked={value.includes(option.value)} onChange={() => toggle(option.value)} />
        ))}
      </div>
    </Field>
  );
}
