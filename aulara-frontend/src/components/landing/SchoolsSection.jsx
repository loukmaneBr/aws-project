import { useEffect, useMemo, useState } from 'react';
import { SearchX } from 'lucide-react';
import { Blobs, SectionDivider } from '@/components/ui/Decor';
import { SearchInput, Select } from '@/components/ui/Input';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Reveal } from '@/components/ui/Reveal';
import { Button } from '@/components/ui/Button';
import { SchoolCard, SchoolCardSkeleton } from './SchoolCard';
import { SectionHeading } from './SectionHeading';
import { useI18n } from '@/hooks/useI18n';
import { usePublicSchools } from '@/hooks/usePublicSchools';
import { levelLabel } from '@/utils/labels';

const LEVEL_ORDER = ['Kindergarten', 'Primary', 'Middle', 'High', 'Vocational'];

/**
 * The public directory: live schools from the API (`GET /api/public/schools`). The search text (`q`: name or city) and the city filter (`city`) are answered by the server
 * (the search is sent once typing pauses); the server has no level filter, so that one is applied here to what came back.
 */
export function SchoolsSection() {
  const { t, formatNumber } = useI18n();
  const [query, setQuery] = useState('');
  const [sentQuery, setSentQuery] = useState('');
  const [city, setCity] = useState('');
  const [level, setLevel] = useState('');
  const { schools, catalog, loading, error, reload } = usePublicSchools({ q: sentQuery, city });

  useEffect(() => {
    const timer = setTimeout(() => setSentQuery(query.trim()), 300);
    return () => clearTimeout(timer);
  }, [query]);

  // The filter options come from the whole directory, so choosing a city does not shrink the list of cities.
  const cities = useMemo(() => [...new Set(catalog.map((school) => school.city).filter(Boolean))].sort(), [catalog]);
  const levels = useMemo(() => LEVEL_ORDER.filter((name) => catalog.some((school) => (school.levels ?? []).includes(name))), [catalog]);

  const visible = useMemo(() => schools.filter((school) => !level || (school.levels ?? []).includes(level)), [schools, level]);

  const reset = () => {
    setQuery('');
    setSentQuery('');
    setCity('');
    setLevel('');
  };

  const firstLoad = loading && schools.length === 0;

  return (
    <section id="schools" className="relative scroll-mt-20 overflow-hidden bg-surface-muted pt-20 sm:pt-24">
      <Blobs layout="a" />
      <div className="container-page relative pb-16 sm:pb-20">
        <Reveal>
          <SectionHeading
            eyebrow={t('schools.eyebrow', 'Our network')}
            title={t('schools.publicTitle', 'Our Schools')}
            subtitle={t('schools.subtitle', 'Discover the schools that run on Aulara. Open a school page to see its programmes and sign in.')}
          />
        </Reveal>

        <Reveal delay={100} className="mt-10 grid gap-4 rounded-xl border border-slate-100 bg-surface p-4 shadow-soft sm:grid-cols-2 lg:grid-cols-[1fr_14rem_14rem]">
          <SearchInput
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder={t('schools.publicSearch', 'Search by school name or city…')}
            className="sm:col-span-2 lg:col-span-1"
          />
          <Select
            aria-label={t('schools.filterCity', 'Filter by city')}
            value={city}
            onChange={(event) => setCity(event.target.value)}
            placeholder={t('schools.allCities', 'All cities')}
            options={cities.map((name) => ({ value: name, label: name }))}
          />
          <Select
            aria-label={t('schools.filterLevel', 'Filter by level')}
            value={level}
            onChange={(event) => setLevel(event.target.value)}
            placeholder={t('schools.allLevels', 'All levels')}
            options={levels.map((name) => ({ value: name, label: levelLabel(t, name) }))}
          />
        </Reveal>

        {error && !loading ? (
          <div className="mt-6 rounded-xl border border-dashed border-slate-300 bg-surface">
            <ErrorState error={error} onRetry={reload} title={t('schools.loadError', 'We could not load the schools')} />
          </div>
        ) : firstLoad ? (
          <>
            <p className="mt-6 text-sm text-slate-600" role="status">
              {t('common.loading', 'Loading')}…
            </p>
            <ul className="mt-4 grid gap-6 sm:grid-cols-2 lg:grid-cols-3" aria-hidden="true">
              {[0, 1, 2, 3, 4, 5].map((key) => (
                <li key={key}>
                  <SchoolCardSkeleton />
                </li>
              ))}
            </ul>
          </>
        ) : (
          <>
            <p className="mt-6 text-sm text-slate-600" aria-live="polite">
              {t('schools.count', '{count} schools', { count: formatNumber(visible.length) })}
            </p>

            {visible.length === 0 ? (
              <div className="mt-4 rounded-xl border border-dashed border-slate-300 bg-surface">
                <EmptyState
                  icon={SearchX}
                  title={t('schools.noResults', 'No schools match your search')}
                  description={t('schools.noResultsHint', 'Try another name or clear the filters.')}
                  action={
                    <Button variant="outline" onClick={reset}>
                      {t('schools.clear', 'Clear filters')}
                    </Button>
                  }
                />
              </div>
            ) : (
              <ul className="mt-4 grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
                {visible.map((school, index) => (
                  <Reveal as="li" key={school.slug} delay={(index % 3) * 90}>
                    <SchoolCard school={school} />
                  </Reveal>
                ))}
              </ul>
            )}
          </>
        )}
      </div>
      <SectionDivider to="white" />
    </section>
  );
}
