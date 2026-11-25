import { cn } from '@/utils/cn';
import { initials } from '@/utils/format';
import { AVATAR_TONES, hashString } from '@/utils/tones';

const SIZES = { xs: 'h-7 w-7 text-[11px]', sm: 'h-8 w-8 text-xs', md: 'h-10 w-10 text-sm', lg: 'h-12 w-12 text-base', xl: 'h-16 w-16 text-xl' };

export function Avatar({ name, src, size = 'md', className }) {
  const tone = AVATAR_TONES[hashString(name) % AVATAR_TONES.length];
  if (src) {
    return <img src={src} alt={name} className={cn('shrink-0 rounded-full object-cover', SIZES[size], className)} />;
  }
  return (
    <span
      aria-hidden="true"
      className={cn('inline-grid shrink-0 place-items-center rounded-full font-semibold', tone, SIZES[size], className)}
    >
      {initials(name)}
    </span>
  );
}
