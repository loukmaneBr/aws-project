import { LazyImage } from '@/components/ui/LazyImage';
import { useI18n } from '@/hooks/useI18n';
import { monogramStyle } from '@/theme/schoolTheme';
import { cn } from '@/utils/cn';
import { initials } from '@/utils/format';

/**
 * A school's cover photo, from the API. It lazy-loads, carries alt text with the school's name, and if the photo is
 * missing or fails to load it falls back to a neutral tile with the school's initials in the school's own colour
 * (never a broken image).
 */
export function SchoolCover({ school, src, eager = false, className, imgClassName }) {
  const { t } = useI18n();
  const custom = monogramStyle(school);
  return (
    <LazyImage
      eager={eager}
      src={src ?? school.coverUrl}
      alt={t('schools.coverAlt', 'Campus of {school}', { school: school.name })}
      className={className}
      imgClassName={imgClassName}
      fallback={
        <span
          aria-hidden="true"
          style={custom ?? undefined}
          className={cn('grid h-full w-full place-items-center text-5xl font-bold tracking-wide', !custom && 'bg-ocean-700 text-on-dark')}
        >
          {initials(school.name)}
        </span>
      }
    />
  );
}
