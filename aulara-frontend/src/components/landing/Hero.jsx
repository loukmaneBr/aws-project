import { ArrowRight } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { useI18n } from '@/hooks/useI18n';
import { PHOTOS, unsplash } from '@/data/images';

export function Hero() {
  const { t } = useI18n();

  const scrollToSchools = (event) => {
    event.preventDefault();
    document.getElementById('schools')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    window.history.replaceState(null, '', '/#schools');
  };

  return (
    <section id="home" className="relative overflow-hidden bg-white dark:bg-[#0a1628]">
      <div className="grid lg:grid-cols-2">
        {/* Left: content panel — off-white/dark-navy ground, all text on the slate ramp so it flips with the
            site's dark mode automatically (only the panel fill itself needs an explicit dark: override, since
            #0a1628 isn't the shared --surface dark value). */}
        <div className="flex flex-col justify-center px-6 py-16 sm:px-10 sm:py-20 lg:px-16 lg:py-24">
          <div className="mx-auto w-full max-w-xl lg:mx-0">
            <div className="flex animate-fade-up items-center gap-2.5">
              <span className="h-0.5 w-7 rounded-full bg-primary-500" aria-hidden="true" />
              <span className="text-sm font-semibold text-primary-700 dark:text-primary-400">
                {t('landing.hero.eyebrow', 'School Management Platform')}
              </span>
            </div>

            <h1 className="mt-6 animate-fade-up font-display text-4xl font-extrabold leading-[1.1] tracking-tight text-slate-900 [animation-delay:80ms] sm:text-5xl">
              {t('landing.hero.headlineLine1', 'Empowering Schools,')}
              <br />
              <span className="bg-gradient-to-r from-primary-500 to-secondary-500 bg-clip-text text-transparent">
                {t('landing.hero.headlineLine2', 'Inspiring Futures')}
              </span>
            </h1>

            <p className="mt-6 max-w-md animate-fade-up text-base leading-relaxed text-slate-600 [animation-delay:160ms] sm:text-lg">
              {t(
                'landing.hero.subheading',
                'Aulara connects students, educators, and administrators on one unified platform — simplifying enrollment, tracking, and communication across your entire school network.',
              )}
            </p>

            <div className="mt-8 flex animate-fade-up flex-wrap items-center gap-3 [animation-delay:240ms]">
              <Button variant="gradient" size="lg" to="/#schools" onClick={scrollToSchools} iconEnd={ArrowRight}>
                {t('landing.hero.explore', 'Explore Schools')}
              </Button>
              <Button variant="ghostOutline" size="lg" to="/login">
                {t('landing.hero.loginPortal', 'Login to Portal')}
              </Button>
            </div>
          </div>
        </div>

        {/* Right: photo panel — full-height on desktop, a fixed band on mobile where there's no second
            column for it to fill. */}
        <div className="group relative h-[380px] overflow-hidden bg-slate-100 dark:bg-[#0d1f35] sm:h-[460px] lg:h-auto">
          <img
            src={unsplash(PHOTOS.hero, 1200, 1000)}
            alt={t('landing.hero.imageAlt', 'Modern multi-level library interior with bookshelves')}
            fetchPriority="high"
            decoding="async"
            className="absolute inset-0 h-full w-full animate-fade-in object-cover object-center transition-transform duration-700 ease-out group-hover:scale-105"
          />

          {/* Vignette blending the photo into the panel at the seam — the seam is the photo's start edge, which
              CSS logical `bg-gradient-to-r` + `rtl:bg-gradient-to-l` keeps correct when the grid mirrors in RTL. */}
          <div
            className="pointer-events-none absolute inset-0 hidden bg-gradient-to-r from-white to-[22%] to-transparent rtl:bg-gradient-to-l lg:block dark:from-[#0a1628]"
            aria-hidden="true"
          />
        </div>
      </div>
    </section>
  );
}
