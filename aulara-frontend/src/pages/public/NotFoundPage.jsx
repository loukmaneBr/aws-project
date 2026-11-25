import { Compass } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { useI18n } from '@/hooks/useI18n';
import { usePageTitle } from '@/hooks/usePageTitle';

export default function NotFoundPage({ variant = 'page' }) {
  const { t } = useI18n();
  const school = variant === 'school';
  const title = school ? t('notFound.schoolTitle', 'School not found') : t('notFound.title', 'Page not found');
  usePageTitle(title);

  return (
    <section className="container-page grid min-h-[60vh] place-items-center py-20 text-center">
      <div>
        <span className="mx-auto grid h-16 w-16 place-items-center rounded-full bg-primary-50 text-primary-600 dark:bg-primary-500/10 dark:text-primary-400">
          <Compass className="h-8 w-8" aria-hidden="true" />
        </span>
        <p className="mt-6 text-sm font-semibold uppercase tracking-wider text-primary-700 dark:text-primary-300">404</p>
        <h1 className="mt-2 text-3xl font-bold sm:text-4xl">{title}</h1>
        <p className="mx-auto mt-3 max-w-md text-slate-600">
          {school
            ? t('notFound.schoolBody', 'This school does not exist or its page is not available right now.')
            : t('notFound.body', 'The page you are looking for has moved or never existed.')}
        </p>
        <div className="mt-8 flex flex-wrap justify-center gap-3">
          <Button to="/">{t('notFound.home', 'Back to home')}</Button>
          <Button variant="outline" to="/#schools">
            {t('notFound.browse', 'Browse schools')}
          </Button>
        </div>
      </div>
    </section>
  );
}
