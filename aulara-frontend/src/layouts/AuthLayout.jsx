import { Link } from 'react-router-dom';
import { ArrowLeft, ChartLine, CircleCheck, MapPin, ShieldCheck, UsersRound } from 'lucide-react';
import { DarkModeToggle } from '@/components/common/DarkModeToggle';
import { LanguageSwitcher } from '@/components/common/LanguageSwitcher';
import { LazyImage } from '@/components/ui/LazyImage';
import { Logo } from '@/components/ui/Logo';
import { SchoolCover } from '@/components/ui/SchoolCover';
import { SchoolLogo } from '@/components/ui/SchoolLogo';
import { useI18n } from '@/hooks/useI18n';
import { usePageTitle } from '@/hooks/usePageTitle';

/**
 * Split layout for login / forgot password: a brand panel on one side, the form on the other (the panel is
 * hidden on small screens). The panel runs Ocean → Violet with soft Orchid and Lime glows.
 *
 * When `school` is given (a school's branded login) the panel shows that school's photo instead — clean, with no
 * overlay — and puts its name and tagline on a card. Its colour also replaces Ocean in the accents. On small
 * screens, where the panel is hidden, the photo becomes a banner above the form.
 */
export default function AuthLayout({ title, subtitle, school, children, footer }) {
  const { t } = useI18n();
  usePageTitle(title);

  const photo = school?.coverUrl || null;
  const coverAlt = school ? t('schools.coverAlt', 'Campus of {school}', { school: school.name }) : '';

  const bullets = [
    { icon: UsersRound, text: t('auth.panel.b1', 'Every school with its own branding, users and data') },
    { icon: ShieldCheck, text: t('auth.panel.b2', 'Role-based access for admins, teachers, students and parents') },
    { icon: ChartLine, text: t('auth.panel.b3', 'Real-time grades, attendance and fees in one place') },
  ];

  return (
    <div className="flex min-h-screen flex-col bg-surface">
      <div className="grid flex-1 lg:grid-cols-[5fr_6fr]">
      {/* The gradient stays underneath the photo, so the panel is still branded while the photo loads (or if it fails). */}
      <aside className="relative hidden overflow-hidden bg-gradient-to-br from-primary-600 via-secondary-600 to-secondary-800 p-12 text-white lg:flex lg:flex-col lg:justify-between rtl:bg-gradient-to-bl">
        {photo ? (
          <LazyImage eager bare src={photo} alt={coverAlt} className="absolute inset-0 h-full w-full" />
        ) : (
          <>
            <div className="absolute inset-0 bg-dots [background-size:26px_26px]" aria-hidden="true" />
            <div className="absolute -bottom-32 -end-32 h-96 w-96 rounded-full bg-accent-1-500/25 blur-2xl" aria-hidden="true" />
            <div className="absolute -top-24 -start-24 h-72 w-72 rounded-full bg-accent-2-500/15 blur-2xl" aria-hidden="true" />
          </>
        )}

        <div className="relative">
          {photo ? (
            <span className="inline-flex rounded-xl bg-surface px-3 py-2">
              <Logo />
            </span>
          ) : (
            <Logo variant="light" />
          )}
        </div>

        <div className="relative max-w-md">
          {school && photo ? (
            <div className="rounded-2xl border-t-4 border-primary-500 bg-surface p-6">
              <div className="flex items-center gap-4">
                <SchoolLogo school={school} size="lg" />
                <div className="min-w-0">
                  <h2 className="text-2xl font-extrabold leading-tight text-slate-900">{school.name}</h2>
                  <p className="mt-0.5 text-slate-600">{school.tagline}</p>
                </div>
              </div>
              <p className="mt-4 flex items-center gap-2 border-t border-slate-100 pt-4 text-sm text-slate-600">
                <MapPin className="h-4 w-4 shrink-0 text-primary-600 dark:text-primary-400" aria-hidden="true" />
                {school.city}, {school.country}
              </p>
              <p className="mt-2 text-sm text-slate-600">{t('auth.panel.school', 'You are signing in to the {school} space on Aulara.', { school: school.name })}</p>
            </div>
          ) : school ? (
            <>
              <SchoolLogo school={school} size="xl" ring />
              <h2 className="mt-6 text-4xl font-extrabold leading-tight text-white">{school.name}</h2>
              <p className="mt-3 text-lg text-white/90">{school.tagline}</p>
              <p className="mt-6 text-sm text-white/90">
                {t('auth.panel.school', 'You are signing in to the {school} space on Aulara.', { school: school.name })}
              </p>
            </>
          ) : (
            <>
              <h2 className="text-4xl font-extrabold leading-tight text-white">
                {t('auth.panel.title', 'One platform. Every school.')}
              </h2>
              <p className="mt-3 text-lg text-white/90">{t('auth.panel.subtitle', 'Sign in to manage classes, grades, attendance and fees.')}</p>
              <ul className="mt-8 space-y-4">
                {bullets.map((bullet) => (
                  <li key={bullet.text} className="flex items-start gap-3">
                    <span className="mt-0.5 grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-white/15">
                      <bullet.icon className="h-4 w-4" aria-hidden="true" />
                    </span>
                    <span className="text-white">{bullet.text}</span>
                  </li>
                ))}
              </ul>
            </>
          )}
        </div>

        {!photo && (
          <p className="relative flex items-center gap-2 text-sm text-white/90">
            <CircleCheck className="h-4 w-4" aria-hidden="true" />
            {t('auth.panel.footer', 'Trusted by schools in four countries')}
          </p>
        )}
      </aside>

      <main className="flex flex-col">
        <div className="flex items-center justify-between gap-4 p-5 sm:p-8">
          <div className="lg:hidden">
            <Logo />
          </div>
          <Link
            to="/"
            className="hidden items-center gap-2 rounded-lg px-2 py-1.5 text-sm font-medium text-slate-600 transition hover:text-primary-700 lg:inline-flex dark:hover:text-primary-300"
          >
            <ArrowLeft className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
            {t('auth.backToSite', 'Back to website')}
          </Link>
          <div className="flex items-center gap-2">
            <DarkModeToggle />
            <LanguageSwitcher />
          </div>
        </div>

        <div className="mx-auto flex w-full max-w-md flex-1 flex-col justify-center px-5 pb-12 sm:px-0">
          {school && photo && (
            <div className="mb-8 lg:hidden">
              <SchoolCover eager school={school} className="h-40 rounded-xl sm:h-48" />
              <SchoolLogo school={school} size="lg" ring className="relative -mt-8 ms-4" />
            </div>
          )}
          <h1 className="text-3xl font-bold text-slate-900">{title}</h1>
          {subtitle && <p className="mt-2 text-slate-600">{subtitle}</p>}
          <div className="mt-8">{children}</div>
          {footer && <div className="mt-8">{footer}</div>}
        </div>
      </main>
      </div>
    </div>
  );
}
