import { Link } from 'react-router-dom';
import { Card, CardHeader } from '@/components/ui/Card';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';
import { ICON_TONES } from '@/utils/tones';

/** actions: [{ to, icon, label, tone? }] */
export function QuickActions({ actions, className }) {
  const { t } = useI18n();
  return (
    <Card className={className}>
      <CardHeader title={t('dash.quickActions', 'Quick actions')} />
      <ul className="grid grid-cols-2 gap-3">
        {actions.map((action) => (
          <li key={action.label}>
            <Link
              to={action.to}
              className="flex h-full flex-col items-start gap-3 rounded-xl border border-slate-100 p-4 transition hover:-translate-y-0.5 hover:border-primary-200 hover:bg-primary-50/40 hover:shadow-soft dark:hover:border-primary-500/30 dark:hover:bg-primary-500/10"
            >
              <span className={cn('grid h-10 w-10 place-items-center rounded-lg', ICON_TONES[action.tone ?? 'primary'])}>
                <action.icon className="h-5 w-5" aria-hidden="true" />
              </span>
              <span className="text-sm font-semibold text-slate-800">{action.label}</span>
            </Link>
          </li>
        ))}
      </ul>
    </Card>
  );
}
