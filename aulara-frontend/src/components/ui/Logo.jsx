import { Link } from 'react-router-dom';
import { GraduationCap } from 'lucide-react';
import { cn } from '@/utils/cn';

/**
 * Aulara wordmark. Always the fixed Aulara Ocean (`ocean`, not `primary`), so it stays put when a school
 * re-themes the app. `light` is for dark / coloured backgrounds.
 */
export function Logo({ variant = 'default', to = '/', showText = true, className }) {
  const light = variant === 'light';
  const content = (
    <span className={cn('inline-flex items-center gap-2.5', className)}>
      <span
        className={cn(
          'grid h-9 w-9 place-items-center rounded-xl',
          light ? 'bg-white text-ocean-700' : 'bg-gradient-to-br from-ocean-500 to-secondary-500 text-white shadow-soft',
        )}
      >
        <GraduationCap className="h-5 w-5" aria-hidden="true" />
      </span>
      {showText && <span className={cn('text-xl font-bold tracking-tight', light ? 'text-white' : 'text-slate-900')}>Aulara</span>}
    </span>
  );
  if (!to) return content;
  return (
    <Link to={to} aria-label="Aulara" className="inline-flex rounded-lg">
      {content}
    </Link>
  );
}
