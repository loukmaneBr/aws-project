import { Link } from 'react-router-dom';
import { ArrowRight, MapPin, Users } from 'lucide-react';
import { Badge } from '@/components/ui/Badge';
import { SchoolCover } from '@/components/ui/SchoolCover';
import { SchoolLogo } from '@/components/ui/SchoolLogo';
import { useI18n } from '@/hooks/useI18n';
import { levelLabel } from '@/utils/labels';
import { levelTone } from '@/utils/tones';
import { buttonVariants } from '@/components/ui/Button';
import { Skeleton } from '@/components/ui/Skeleton';
import { cn } from '@/utils/cn';

/** The card's shape while the schools are loading. */
export function SchoolCardSkeleton() {
  return (
    <div className="overflow-hidden rounded-xl border border-slate-100 bg-surface shadow-soft">
      <Skeleton className="aspect-[16/10] rounded-none" />
      <div className="space-y-3 px-5 pb-5 pt-11">
        <Skeleton className="h-5 w-2/3" />
        <Skeleton className="h-4 w-1/2" />
        <div className="flex gap-2">
          <Skeleton className="h-5 w-16" />
          <Skeleton className="h-5 w-20" />
        </div>
        <Skeleton className="mt-4 h-10 w-full" />
      </div>
    </div>
  );
}

/**
 * Public school card, from the API. The "View School" link is stretched over the card so the whole card is
 * clickable. `studentCount` is shown only when the API provides it — never a made-up number.
 */
export function SchoolCard({ school, studentCount }) {
  const { t, formatNumber } = useI18n();
  return (
    <article className="group relative flex h-full flex-col overflow-hidden rounded-xl border border-slate-100 bg-surface shadow-soft transition duration-300 hover:-translate-y-1.5 hover:shadow-soft-lg">
      <div className="relative">
        <SchoolCover school={school} className="aspect-[16/10]" imgClassName="transition-transform duration-500 group-hover:scale-105" />
        <SchoolLogo school={school} size="lg" ring className="absolute -bottom-8 start-5" />
      </div>

      <div className="flex flex-1 flex-col px-5 pb-5 pt-11">
        <h3 className="text-lg font-semibold text-slate-900">{school.name}</h3>
        <p className="mt-1 flex items-center gap-1.5 text-sm text-slate-500">
          <MapPin className="h-4 w-4 shrink-0" aria-hidden="true" />
          {[school.city, school.country].filter(Boolean).join(', ')}
        </p>
        <div className="mt-3 flex flex-wrap gap-1.5">
          {(school.levels ?? []).map((level) => (
            <Badge key={level} tone={levelTone(level)}>
              {levelLabel(t, level)}
            </Badge>
          ))}
        </div>
        {typeof studentCount === 'number' && (
          <p className="mt-4 flex items-center gap-2 text-sm text-slate-600">
            <Users className="h-4 w-4 text-primary-600 dark:text-primary-400" aria-hidden="true" />
            <span className="font-semibold text-slate-900">{formatNumber(studentCount)}</span>
            {t('schools.students', 'students')}
          </p>
        )}
        <Link
          to={`/schools/${school.slug}`}
          className={cn(buttonVariants.primary, 'mt-5 inline-flex h-10 w-full items-center justify-center gap-2 rounded-lg px-4 text-sm font-semibold transition after:absolute after:inset-0 after:content-[""]')}
        >
          {t('schools.view', 'View School')}
          <ArrowRight className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
          <span className="sr-only">— {school.name}</span>
        </Link>
      </div>
    </article>
  );
}
