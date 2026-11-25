import { Building2, ChartLine, ShieldCheck, UsersRound } from 'lucide-react';
import { Blobs, SectionDivider } from '@/components/ui/Decor';
import { LazyImage } from '@/components/ui/LazyImage';
import { Reveal } from '@/components/ui/Reveal';
import { SectionHeading } from './SectionHeading';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';
import { PHOTOS, unsplash } from '@/data/images';
import { ICON_TONES } from '@/utils/tones';

export function AboutSection() {
  const { t } = useI18n();

  // Mission / vision / story each carry one brand colour on their start border.
  const pillars = [
    {
      border: 'border-primary-500',
      title: t('about.mission', 'Our mission'),
      text: t('about.missionText', 'Give every school the tools of a great one: simple, reliable software that frees teachers to teach.'),
    },
    {
      border: 'border-secondary-500',
      title: t('about.vision', 'Our vision'),
      text: t('about.visionText', 'A connected education system where schools, teachers, students and families share one clear picture of progress.'),
    },
    {
      border: 'border-accent-1-500',
      title: t('about.story', 'Our story'),
      text: t('about.storyText', 'Aulara started in a staff room, replacing spreadsheets and paper registers. Today it powers schools across three continents.'),
    },
  ];

  // One brand colour per feature icon: Ocean, Violet, Orchid, Lime.
  const features = [
    { tone: 'primary', icon: Building2, title: t('about.f1.title', 'Multi-school management'), text: t('about.f1.text', 'Every school has its own branding, users and data — fully isolated.') },
    { tone: 'secondary', icon: ShieldCheck, title: t('about.f2.title', 'Secure by design'), text: t('about.f2.text', 'Role-based access keeps each person to exactly what they need.') },
    { tone: 'accent-1', icon: UsersRound, title: t('about.f3.title', 'Parents connected'), text: t('about.f3.textNotify', 'Families follow attendance, fees and notifications in real time.') },
    { tone: 'accent-2', icon: ChartLine, title: t('about.f4.title', 'Real-time grades'), text: t('about.f4.text', 'Marks, averages and report cards update the moment teachers save.') },
  ];

  return (
    <section id="about" className="relative scroll-mt-20 overflow-hidden bg-surface pt-20 sm:pt-24">
      <Blobs layout="b" />
      <div className="container-page relative pb-16 sm:pb-20">
        <div className="grid items-center gap-12 lg:grid-cols-2 lg:gap-16">
          <Reveal className="relative">
            <div className="absolute -bottom-4 -end-4 h-full w-full rounded-2xl bg-gradient-to-br from-primary-100 to-secondary-100 rtl:bg-gradient-to-bl dark:from-primary-500/15 dark:to-secondary-500/15" aria-hidden="true" />
            <LazyImage
              src={unsplash(PHOTOS.about, 1000, 800)}
              alt={t('about.imageAlt', 'A teacher at the board with students raising their hands')}
              className="relative aspect-[5/4] rounded-2xl shadow-soft-lg"
            />
          </Reveal>

          <Reveal delay={120}>
            <SectionHeading
              className="mx-0 text-start rtl:text-start [&>span]:mx-0"
              eyebrow={t('about.eyebrow', 'About us')}
              title={t('about.title', 'Built for the way schools really work')}
            />
            <div className="mt-8 space-y-6">
              {pillars.map((pillar) => (
                <div key={pillar.title} className={cn('border-s-4 ps-5', pillar.border)}>
                  <h3 className="text-lg font-semibold text-slate-900">{pillar.title}</h3>
                  <p className="mt-1 text-slate-600">{pillar.text}</p>
                </div>
              ))}
            </div>
          </Reveal>
        </div>

        <ul className="mt-16 grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
          {features.map((feature, index) => (
            <Reveal as="li" key={feature.title} delay={index * 90} className="rounded-xl border border-slate-100 bg-surface p-6 shadow-soft transition duration-300 hover:-translate-y-1 hover:shadow-soft-lg">
              <span className={cn('grid h-14 w-14 place-items-center rounded-full', ICON_TONES[feature.tone])}>
                <feature.icon className="h-6 w-6" aria-hidden="true" />
              </span>
              <h3 className="mt-5 text-base font-semibold text-slate-900">{feature.title}</h3>
              <p className="mt-2 text-sm leading-relaxed text-slate-600">{feature.text}</p>
            </Reveal>
          ))}
        </ul>
      </div>
      <SectionDivider to="muted" />
    </section>
  );
}
