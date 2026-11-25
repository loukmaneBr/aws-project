import { forwardRef } from 'react';
import { Link } from 'react-router-dom';
import { Loader2 } from 'lucide-react';
import { cn } from '@/utils/cn';

const BASE =
  'inline-flex items-center justify-center whitespace-nowrap rounded-lg font-semibold transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-offset-2 disabled:pointer-events-none disabled:opacity-50';

/**
 * Text on a fill always uses that colour's `on` token: white on Ocean / Violet / Tangerine, dark slate on Orchid / Lime.
 * White on the default Ocean (#3366E6) is 5.0:1, so primary buttons are WCAG AA at 500. A school's own colour is checked when it is chosen
 * (`pickOnColor` in theme/scale.js picks white or dark text, whichever reaches AA).
 */
export const buttonVariants = {
  /** Ocean — the main action. */
  primary: 'bg-primary-500 text-primary-on shadow-sm hover:bg-primary-600 active:bg-primary-700 focus-visible:ring-primary-500',
  /** Violet — the supporting action. */
  secondary: 'bg-secondary-500 text-secondary-on shadow-sm hover:bg-secondary-600 active:bg-secondary-700 focus-visible:ring-secondary-500',
  /** White with an Ocean border. */
  outline: 'border border-primary-500 bg-surface text-primary-700 hover:bg-primary-50 focus-visible:ring-primary-500 dark:text-primary-300 dark:hover:bg-primary-500/10',
  /** Tangerine — a call-to-action highlight, used sparingly. Uses the 600 step so white text is AA (5.2:1). */
  cta: 'bg-accent-3-600 text-accent-3-on shadow-sm hover:bg-accent-3-700 active:bg-accent-3-800 focus-visible:ring-accent-3-500',
  ghost: 'text-slate-600 hover:bg-slate-100 hover:text-slate-900 focus-visible:ring-primary-500',
  danger: 'bg-danger-600 text-on-dark shadow-sm hover:bg-danger-700 focus-visible:ring-danger-500',
  /** Hero buttons — sit on top of the photo/gradient. */
  white: 'bg-white text-primary-700 shadow-sm hover:bg-primary-50 focus-visible:ring-white focus-visible:ring-offset-primary-600',
  outlineLight: 'border border-white bg-transparent text-white hover:bg-white/15 focus-visible:ring-white focus-visible:ring-offset-primary-600',
  /** Ocean gradient with a colour-matched glow — the split hero's main CTA. */
  gradient: 'bg-gradient-to-br from-primary-400 to-primary-600 text-primary-on shadow-primary hover:shadow-lg hover:-translate-y-0.5 active:translate-y-0 focus-visible:ring-primary-500',
  /** A bordered ghost that reads on either a light or dark panel (the split hero's secondary CTA). */
  ghostOutline:
    'border border-slate-300 bg-transparent text-slate-700 hover:bg-slate-100 focus-visible:ring-primary-500 dark:border-white/15 dark:text-white dark:hover:bg-white/10',
};

const SIZES = {
  sm: 'h-9 gap-1.5 px-3 text-sm',
  md: 'h-10 gap-2 px-4 text-sm',
  lg: 'h-12 gap-2 px-6 text-base',
};

export const Button = forwardRef(function Button(
  { variant = 'primary', size = 'md', icon: Icon, iconEnd: IconEnd, loading = false, to, href, className, children, type = 'button', disabled, ...props },
  ref,
) {
  const classes = cn(BASE, buttonVariants[variant], SIZES[size], className);
  const content = (
    <>
      {loading ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : Icon && <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />}
      {children}
      {IconEnd && <IconEnd className="h-4 w-4 shrink-0 rtl:rotate-180" aria-hidden="true" />}
    </>
  );

  if (to) {
    return (
      <Link ref={ref} to={to} className={classes} {...props}>
        {content}
      </Link>
    );
  }
  if (href) {
    return (
      <a ref={ref} href={href} className={classes} {...props}>
        {content}
      </a>
    );
  }
  return (
    <button ref={ref} type={type} className={classes} disabled={disabled || loading} {...props}>
      {content}
    </button>
  );
});

/** Icon-only button. `label` is required: it is both the accessible name and the tooltip. */
export const IconButton = forwardRef(function IconButton({ label, icon: Icon, tone = 'default', className, ...props }, ref) {
  return (
    <button
      ref={ref}
      type="button"
      aria-label={label}
      title={label}
      className={cn(
        'inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-lg text-slate-500 transition hover:bg-slate-100 hover:text-slate-900 focus-visible:ring-2 focus-visible:ring-primary-500',
        tone === 'danger' && 'hover:bg-danger-50 hover:text-danger-700 dark:hover:bg-danger-500/10 dark:hover:text-danger-300',
        className,
      )}
      {...props}
    >
      <Icon className="h-5 w-5" aria-hidden="true" />
    </button>
  );
});
