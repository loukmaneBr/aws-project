import { useEffect, useState } from 'react';
import { monogramStyle } from '@/theme/schoolTheme';
import { cn } from '@/utils/cn';
import { initials } from '@/utils/format';

const SIZES = {
  xs: 'h-7 w-7 rounded-lg text-[11px]',
  sm: 'h-9 w-9 rounded-lg text-xs',
  md: 'h-11 w-11 rounded-xl text-sm',
  lg: 'h-16 w-16 rounded-full text-xl',
  xl: 'h-24 w-24 rounded-full text-3xl',
};

/**
 * A school's logo: the image from the API (`school.logoUrl`, an absolute URL) if there is one and it loads, otherwise a
 * monogram of the school's initials in the school's own colour (its preset / custom brand colour, or Aulara Ocean by
 * default) — even on pages themed differently. A logo that fails to load falls back to the monogram, never a broken image.
 */
export function SchoolLogo({ school, size = 'md', ring = false, className }) {
  const [broken, setBroken] = useState(false);
  useEffect(() => setBroken(false), [school?.logoUrl]);

  const shared = cn('shrink-0', SIZES[size], ring && 'ring-4 ring-surface shadow-soft', className);
  if (school?.logoUrl && !broken) {
    return (
      <img
        src={school.logoUrl}
        alt={`${school.name} logo`}
        loading="lazy"
        decoding="async"
        onError={() => setBroken(true)}
        className={cn(shared, 'bg-white object-cover')}
      />
    );
  }
  const custom = monogramStyle(school);
  return (
    <span
      aria-hidden="true"
      style={custom ?? undefined}
      className={cn(shared, 'inline-grid place-items-center font-bold', !custom && 'bg-ocean-700 text-white')}
    >
      {initials(school?.name ?? '')}
    </span>
  );
}
