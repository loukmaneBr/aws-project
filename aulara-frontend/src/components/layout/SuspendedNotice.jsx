import { Ban } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';

/** Shown instead of the app when a Super Admin suspends the school the user belongs to. */
export function SuspendedNotice() {
  const { t } = useI18n();
  const { logout } = useAuth();
  const { currentSchool } = useTenant();
  return (
    <Card className="mx-auto mt-12 max-w-lg text-center">
      <span className="mx-auto grid h-14 w-14 place-items-center rounded-full bg-danger-50 text-danger-600 dark:bg-danger-500/10 dark:text-danger-400">
        <Ban className="h-6 w-6" aria-hidden="true" />
      </span>
      <h1 className="mt-4 text-xl font-semibold text-slate-900">{t('suspended.title', 'This school account is suspended')}</h1>
      <p className="mt-2 text-sm text-slate-500">
        {t('suspended.body', 'Access to {school} has been paused by the platform administrator. Please contact your school office or Aulara support.', {
          school: currentSchool?.name ?? '',
        })}
      </p>
      <Button className="mt-6" variant="outline" onClick={logout}>
        {t('nav.logout', 'Log out')}
      </Button>
    </Card>
  );
}
