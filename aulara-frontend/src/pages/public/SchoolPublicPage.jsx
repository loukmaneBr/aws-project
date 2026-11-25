import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, Calendar, CircleCheck, Globe, LogIn, Mail, MapPin, Phone } from 'lucide-react';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { ErrorState } from '@/components/ui/ErrorState';
import { LazyImage } from '@/components/ui/LazyImage';
import { Reveal } from '@/components/ui/Reveal';
import { SchoolCover } from '@/components/ui/SchoolCover';
import { SchoolLogo } from '@/components/ui/SchoolLogo';
import { Skeleton } from '@/components/ui/Skeleton';
import NotFoundPage from './NotFoundPage';
import { useI18n } from '@/hooks/useI18n';
import { usePageTitle } from '@/hooks/usePageTitle';
import { usePublicSchool } from '@/hooks/usePublicSchools';
import { useSchoolTheme } from '@/hooks/useSchoolTheme';
import { levelLabel } from '@/utils/labels';
import { levelTone } from '@/utils/tones';

/** The page's shape while the school loads. */
function SchoolPageSkeleton() {
  return (
    <div aria-hidden="true">
      <Skeleton className="h-56 rounded-none sm:h-72 lg:h-96" />
      <div className="container-page space-y-4 py-10">
        <Skeleton className="-mt-16 h-24 w-24 rounded-full" />
        <Skeleton className="h-9 w-2/3" />
        <Skeleton className="h-5 w-1/3" />
        <Skeleton className="mt-8 h-24 w-full" />
      </div>
    </div>
  );
}

/** A school's public page: its own branding, description, gallery and a login link — all from the API (`publicDirectoryApi.profile`, `GET /api/public/schools/{slug}`) under the backend's own field names. */
export default function SchoolPublicPage() {
  const { slug } = useParams();
  const { t } = useI18n();
  const { school, loading, error, notFound, reload } = usePublicSchool(slug);
  usePageTitle(school?.name);
  useSchoolTheme(school);

  if (loading) return <SchoolPageSkeleton />;
  if (notFound) return <NotFoundPage variant="school" />;
  if (error) {
    return (
      <section className="container-page py-20">
        <ErrorState error={error} onRetry={reload} title={t('schoolPage.loadError', 'We could not load this school')} />
      </section>
    );
  }
  if (!school) return null;

  // Schools created from the Super Admin console may not have every detail yet.
  const contact = [
    { icon: MapPin, value: school.address },
    { icon: Phone, value: school.phone, href: school.phone && `tel:${school.phone.replace(/\s/g, '')}` },
    { icon: Mail, value: school.email, href: school.email && `mailto:${school.email}` },
    { icon: Globe, value: school.website },
  ].filter((entry) => entry.value);

  return (
    <>
      {/* The cover is a clean photo — no overlay or shadow. The school's name and login sit on the page below it. */}
      <section>
        <div className="relative h-56 sm:h-72 lg:h-96">
          <SchoolCover eager school={school} className="absolute inset-0 h-full w-full" />
          <div className="container-page relative pt-6">
            <Link
              to="/#schools"
              className="inline-flex w-fit items-center gap-2 rounded-lg bg-surface px-3 py-2 text-sm font-medium text-slate-700 shadow-sm transition hover:text-primary-700 dark:hover:text-primary-300"
            >
              <ArrowLeft className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
              {t('schoolPage.back', 'All schools')}
            </Link>
          </div>
        </div>
        <div className="h-1.5 bg-gradient-to-r from-primary-500 to-secondary-500 rtl:bg-gradient-to-l" aria-hidden="true" />

        <div className="container-page">
          <div className="flex animate-fade-up flex-col gap-4 pb-8 lg:flex-row lg:items-start lg:gap-6">
            <SchoolLogo school={school} size="xl" ring className="-mt-12 sm:-mt-14" />
            <div className="min-w-0 lg:flex-1 lg:pt-4">
              <h1 className="text-3xl font-extrabold text-slate-900 sm:text-4xl">{school.name}</h1>
              {school.tagline && <p className="mt-1 text-lg text-slate-600">{school.tagline}</p>}
              <div className="mt-3 flex flex-wrap items-center gap-2">
                <span className="inline-flex items-center gap-1.5 text-sm text-slate-600">
                  <MapPin className="h-4 w-4" aria-hidden="true" />
                  {[school.city, school.country].filter(Boolean).join(', ')}
                </span>
                {(school.levels ?? []).map((level) => (
                  <Badge key={level} tone={levelTone(level)}>
                    {levelLabel(t, level)}
                  </Badge>
                ))}
              </div>
            </div>
            <Button variant="cta" size="lg" icon={LogIn} to={`/login?school=${school.slug}`} className="w-full sm:w-fit lg:ms-auto lg:mt-4 lg:shrink-0">
              {t('schoolPage.login', 'Login to {school}', { school: school.name })}
            </Button>
          </div>
        </div>
      </section>

      <div className="container-page grid gap-8 py-12 lg:grid-cols-3 lg:py-16">
        <div className="space-y-8 lg:col-span-2">
          <Reveal>
            <h2 className="text-2xl font-bold">{t('schoolPage.about', 'About the school')}</h2>
            {school.description && <p className="mt-3 text-lg leading-relaxed text-slate-600">{school.description}</p>}
          </Reveal>

          {school.highlights?.length > 0 && (
          <Reveal delay={80}>
            <h2 className="text-2xl font-bold">{t('schoolPage.highlights', 'Highlights')}</h2>
            <ul className="mt-4 grid gap-3 sm:grid-cols-2">
              {school.highlights.map((highlight) => (
                <li key={highlight} className="flex items-start gap-3 rounded-xl border border-slate-100 bg-surface p-4 shadow-soft">
                  <CircleCheck className="mt-0.5 h-5 w-5 shrink-0 text-accent-2-700 dark:text-accent-2-300" aria-hidden="true" />
                  <span className="font-medium text-slate-800">{highlight}</span>
                </li>
              ))}
            </ul>
          </Reveal>
          )}

          {school.gallery?.length > 0 && (
          <Reveal delay={120}>
            <h2 className="text-2xl font-bold">{t('schoolPage.gallery', 'Life at the school')}</h2>
            <ul className="mt-4 grid grid-cols-2 gap-4 sm:grid-cols-3">
              {school.gallery.map((image, index) => (
                <li key={image} className={index === 0 ? 'col-span-2 sm:col-span-1' : ''}>
                  <LazyImage
                    src={image}
                    alt={t('schoolPage.galleryAlt', 'Students and classrooms at {school}, photo {n}', { school: school.name, n: index + 1 })}
                    className="aspect-[4/3] rounded-xl shadow-soft"
                  />
                </li>
              ))}
            </ul>
          </Reveal>
          )}
        </div>

        <aside className="space-y-6">
          {/* Student / teacher / class counts appear here once the API provides them — never invented client-side. */}
          {school.foundedYear && (
            <Reveal delay={60}>
              <Card>
                <p className="flex items-center justify-center gap-2 text-sm text-slate-500">
                  <Calendar className="h-4 w-4" aria-hidden="true" />
                  {t('schoolPage.founded', 'Founded in {year}', { year: school.foundedYear })}
                </p>
              </Card>
            </Reveal>
          )}

          <Reveal delay={120}>
            <Card>
              <h2 className="text-base font-semibold text-slate-900">{t('schoolPage.contact', 'Contact the school')}</h2>
              <ul className="mt-4 space-y-3.5">
                {contact.map((entry) => (
                  <li key={entry.value} className="flex items-start gap-3 text-sm">
                    <entry.icon className="mt-0.5 h-4 w-4 shrink-0 text-primary-600 dark:text-primary-400" aria-hidden="true" />
                    {entry.href ? (
                      <a href={entry.href} className="break-all text-slate-700 hover:text-primary-700 dark:hover:text-primary-300" dir="ltr">
                        {entry.value}
                      </a>
                    ) : (
                      <span className="text-slate-700">{entry.value}</span>
                    )}
                  </li>
                ))}
              </ul>
            </Card>
          </Reveal>

          <Reveal delay={180}>
            <div className="rounded-xl bg-gradient-to-br from-primary-600 to-secondary-700 p-6 text-white shadow-primary rtl:bg-gradient-to-bl">
              <h2 className="text-lg font-semibold">{t('schoolPage.ctaTitle', 'Students, parents and staff')}</h2>
              <p className="mt-1 text-sm text-white/90">{t('schoolPage.ctaBodyNotify', 'Sign in to see timetables, grades, attendance and notifications.')}</p>
              <Button variant="white" className="mt-5 w-full" icon={LogIn} to={`/login?school=${school.slug}`}>
                {t('nav.login', 'Login')}
              </Button>
            </div>
          </Reveal>
        </aside>
      </div>
    </>
  );
}
