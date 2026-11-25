import { Link } from 'react-router-dom';
import { Bell, BellOff, MailQuestion, RefreshCw } from 'lucide-react';
import { alertText } from '@/components/superadmin/platformUi';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { refreshPlatformAlerts, usePlatformAlerts } from '@/hooks/usePlatformAlerts';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';
import { styleOf } from '@/utils/notifications';

/** The server's severity words, in the look every notification already has (danger = alert, warning, info). */
const TYPE_OF = { danger: 'ALERT', warning: 'WARNING', info: 'INFO' };

/**
 * The platform owner's notifications: what needs attention across the platform right now — past-due subscriptions, suspended
 * schools, signups waiting for a decision (and signups that have not confirmed their email yet), trials ending, schools that
 * asked to leave. They come from `GET /api/platform/stats` (see `usePlatformAlerts`); the backend has no inbox for the platform
 * operator, so there is no read state and no history — an entry disappears when the situation does. (Backend 7 has no route for the platform to send notices, so the page has no "Send notice" button — docs/DEFERRED.md, D8.)
 */
export default function PlatformNotificationsPage() {
  const { t, formatDate, formatNumber } = useI18n();
  const { items, stats, error, loading } = usePlatformAlerts();

  const types = { ALERT: t('notifications.typeAlert', 'Alert'), WARNING: t('notifications.typeWarning', 'Warning'), INFO: t('notifications.typeInfo', 'Information') };

  /** Title, text and where the entry leads. */
  const describe = (item) => {
    if (item.kind === 'UNVERIFIED_SIGNUPS') {
      return {
        title: t('platformNotes.unverifiedTitle', 'Signups waiting for email confirmation'),
        text: t('platformNotes.unverified', '{count} request(s) have not confirmed their email yet. You can vouch for the owner yourself.', { count: formatNumber(item.count) }),
        to: '/app/signups?state=UNVERIFIED',
      };
    }
    return {
      title: item.slug,
      text: alertText(item, t),
      to: item.kind === 'SIGNUP_REVIEW' ? '/app/signups' : `/app/schools/${item.organizationId}`,
    };
  };

  return (
    <>
      <PageHeader
        title={t('nav.notifications', 'Notifications')}
        description={t('platformNotes.subtitle', 'What needs your attention across the platform: schools to look at and signups to decide.')}
        actions={
          <Button variant="outline" size="sm" icon={RefreshCw} onClick={refreshPlatformAlerts}>
            {t('common.refresh', 'Refresh')}
          </Button>
        }
      />
      {error && !stats ? (
        <ErrorState error={error} onRetry={refreshPlatformAlerts} />
      ) : loading && !stats ? (
        <div className="space-y-3" aria-busy="true">
          {[0, 1, 2].map((key) => (
            <Skeleton key={key} className="h-16 w-full" />
          ))}
        </div>
      ) : items.length === 0 ? (
        <Card>
          <EmptyState icon={BellOff} title={t('dash.super.allClear', 'Nothing needs attention right now.')} description={t('platformNotes.note', 'These are the platform’s current alerts, worked out when the page loads and every minute. They have no read state and no history.')} />
        </Card>
      ) : (
        <Card padded={false}>
          <ul className="divide-y divide-slate-100">
            {items.map((item) => {
              const type = TYPE_OF[item.severity] ?? 'INFO';
              const { icon: Icon, box, badge } = styleOf(type);
              const { title, text, to } = describe(item);
              const SignupIcon = item.kind === 'UNVERIFIED_SIGNUPS' ? MailQuestion : Icon;
              return (
                <li key={item.key}>
                  <Link to={to} className="flex gap-3 px-4 py-3.5 transition hover:bg-slate-50">
                    <span className={cn('mt-0.5 grid h-9 w-9 shrink-0 place-items-center rounded-lg', box)}>
                      <SignupIcon className="h-4.5 w-4.5" aria-hidden="true" />
                    </span>
                    <span className="min-w-0 flex-1">
                      <span className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-semibold text-slate-900" dir={item.slug ? 'ltr' : undefined}>{title}</span>
                        <Badge tone={badge}>{types[type]}</Badge>
                      </span>
                      <span className="mt-0.5 block text-sm text-slate-600">{text}</span>
                      <span className="mt-1 block text-xs text-slate-400">
                        {item.since && <>{t('platformNotes.since', 'Since {date}', { date: formatDate(item.since) })} · </>}
                        <span className="text-primary-700 dark:text-primary-300">{t('notifications.open', 'Open')}</span>
                      </span>
                    </span>
                  </Link>
                </li>
              );
            })}
          </ul>
          <p className="flex items-center gap-2 border-t border-slate-100 px-4 py-3 text-xs text-slate-500">
            <Bell className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            {t('platformNotes.note', 'These are the platform’s current alerts, worked out when the page loads and every minute. They have no read state and no history.')}
          </p>
        </Card>
      )}
    </>
  );
}
