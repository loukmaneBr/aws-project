import { useState } from 'react';
import { Link } from 'react-router-dom';
import { GraduationCap, Users } from 'lucide-react';
import { publicPricingApi } from '@/api/publicPricingApi';
import { Button } from '@/components/ui/Button';
import { ErrorState } from '@/components/ui/ErrorState';
import { Reveal } from '@/components/ui/Reveal';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';
import { SectionHeading } from './SectionHeading';

/** What a year saves against twelve months, as a whole percent (the list prices are the server's, never computed here). */
const saving = (band) => {
  const twelve = Number(band.monthlyPrice) * 12;
  return twelve > 0 ? Math.round((1 - Number(band.annualPrice) / twelve) * 100) : 0;
};

/**
 * The public price list (`publicPricingApi.pricing`, `GET /api/public/pricing`): one card per plan band with its limits and its price, monthly or
 * yearly. The bands, limits and prices are whatever the platform has set — nothing here is a fixed number. A school that
 * wants to join registers (`/signup`); the platform operator then accepts or refuses it.
 */
export function PricingSection() {
  const { t, formatCurrency, formatNumber } = useI18n();
  const [interval, setInterval] = useState('MONTHLY');
  const pricing = useAsync((signal) => publicPricingApi.pricing({ signal }), []);
  const bands = pricing.data ? [...pricing.data].sort((a, b) => a.sortOrder - b.sortOrder) : [];
  const annual = interval === 'ANNUAL';
  const best = Math.max(0, ...bands.map(saving));

  return (
    <section id="pricing" className="scroll-mt-20 bg-surface py-20 sm:py-24">
      <div className="container-page">
        <Reveal>
          <SectionHeading
            eyebrow={t('pricing.eyebrow', 'Pricing')}
            title={t('pricing.title', 'A plan for every school')}
            subtitle={t('pricing.subtitle', 'Plans differ only in size and price: how many enrolled students and teachers your school can have.')}
          />
        </Reveal>

        <div className="mt-8 flex justify-center">
          <div role="group" aria-label={t('pricing.billing', 'Billing period')} className="inline-flex rounded-full border border-slate-200 bg-surface-muted p-1">
            {[
              ['MONTHLY', t('pricing.monthly', 'Monthly')],
              ['ANNUAL', best > 0 ? t('pricing.annualSave', 'Yearly · save {percent}%', { percent: best }) : t('pricing.annual', 'Yearly')],
            ].map(([value, label]) => (
              <button
                key={value}
                type="button"
                aria-pressed={interval === value}
                onClick={() => setInterval(value)}
                className={cn(
                  'rounded-full px-4 py-1.5 text-sm font-semibold transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary-500',
                  interval === value ? 'bg-primary-500 text-primary-on shadow-sm' : 'text-slate-600 hover:text-slate-900',
                )}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        {pricing.error ? (
          <div className="mt-8 rounded-xl border border-dashed border-slate-300 bg-surface">
            <ErrorState error={pricing.error} onRetry={pricing.reload} title={t('pricing.loadError', 'We could not load the prices')} />
          </div>
        ) : !pricing.data ? (
          <ul className="mt-8 grid gap-6 md:grid-cols-3" aria-busy="true">
            {[0, 1, 2].map((key) => (
              <li key={key}>
                <Skeleton className="h-72 w-full" />
              </li>
            ))}
          </ul>
        ) : (
          <ul className="mt-8 grid gap-6 md:grid-cols-3">
            {bands.map((band, index) => (
              <li key={band.code}>
                <Reveal delay={index * 80} className="flex h-full flex-col rounded-2xl border border-slate-100 bg-surface p-6 shadow-soft">
                  <h3 className="text-lg font-bold text-slate-900">{band.code}</h3>
                  <p className="mt-4 text-3xl font-extrabold text-slate-900">
                    {formatCurrency(Number(annual ? band.annualPrice : band.monthlyPrice), band.currency)}
                    <span className="ms-1 text-sm font-medium text-slate-500">{annual ? t('pricing.perYear', '/ year') : t('pricing.perMonth', '/ month')}</span>
                  </p>
                  {annual && saving(band) > 0 && <p className="mt-1 text-sm font-medium text-success-700 dark:text-success-300">{t('pricing.save', 'Save {percent}% against paying monthly', { percent: saving(band) })}</p>}
                  <ul className="mt-6 space-y-3 text-sm text-slate-700">
                    <li className="flex items-center gap-2.5">
                      <GraduationCap className="h-4.5 w-4.5 text-primary-600" aria-hidden="true" />
                      {t('pricing.students', 'Up to {count} enrolled students', { count: formatNumber(band.maxActiveStudents) })}
                    </li>
                    {band.maxActiveTeachers != null && (
                      <li className="flex items-center gap-2.5">
                        <Users className="h-4.5 w-4.5 text-primary-600" aria-hidden="true" />
                        {t('pricing.teachers', 'Up to {count} teachers', { count: formatNumber(band.maxActiveTeachers) })}
                      </li>
                    )}
                  </ul>
                </Reveal>
              </li>
            ))}
          </ul>
        )}

        <div className="mt-10 text-center">
          <Button to="/signup" size="lg">
            {t('nav.registerSchool', 'Register your school')}
          </Button>
          <p className="mt-3 text-sm text-slate-500">
            {t('pricing.registerNote', 'The platform team reviews every new school and decides before it goes live.')}{' '}
            <Link to="/login" className="font-semibold text-primary-700 hover:underline dark:text-primary-300">
              {t('pricing.signIn', 'Already part of a school? Sign in')}
            </Link>
          </p>
        </div>
      </div>
    </section>
  );
}
