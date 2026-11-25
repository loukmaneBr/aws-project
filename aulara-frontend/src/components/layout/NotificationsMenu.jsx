import { Link, useNavigate } from 'react-router-dom';
import { Bell, CheckCheck } from 'lucide-react';
import { notificationApi } from '@/api/notificationApi';
import { Dropdown } from '@/components/ui/Dropdown';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { usePlatformAlerts } from '@/hooks/usePlatformAlerts';
import { refreshUnread, useUnreadCount } from '@/hooks/useUnreadCount';
import { cn } from '@/utils/cn';
import { notificationTarget, styleOf } from '@/utils/notifications';

/**
 * The bell: the signed-in person's REAL notifications (notification-service) — their own, newest first — with an unread
 * badge that is refreshed every minute. Opening one marks it read and goes to what it is about when there is somewhere to go.
 * A platform operator belongs to no school and so has no inbox (the server refuses it); its bell is a link to the platform
 * notifications page, with the number of things that need attention (see usePlatformAlerts).
 */
export function NotificationsMenu() {
  const { user } = useAuth();
  // The operator has no inbox and the server refuses it (403): never ask for the unread count, show the platform's alerts instead.
  if (user.role === 'super_admin') return <OperatorBell />;
  return <BellMenu />;
}

/** The platform owner's bell: how many things need attention, and a link to them. */
function OperatorBell() {
  const { t } = useI18n();
  const { items } = usePlatformAlerts();
  const count = items.length;
  return (
    <Link
      to="/app/platform-notifications"
      aria-label={count ? t('platformNotes.bell', 'Notifications, {count} need attention', { count }) : t('topbar.notifications', 'Notifications')}
      className="relative grid h-9 w-9 place-items-center rounded-lg text-slate-500 transition hover:bg-slate-100 hover:text-slate-900"
    >
      <Bell className="h-5 w-5" aria-hidden="true" />
      {count > 0 && (
        <span className="absolute -end-0.5 -top-0.5 grid min-w-[1.1rem] place-items-center rounded-full bg-accent-3-600 px-1 text-[10px] font-semibold leading-4 text-white ring-2 ring-surface">{count > 9 ? '9+' : count}</span>
      )}
    </Link>
  );
}

function BellMenu() {
  const { t } = useI18n();
  const unread = useUnreadCount();

  return (
    <Dropdown
      label={unread ? t('topbar.notificationsUnread', 'Notifications, {count} unread', { count: unread }) : t('topbar.notifications', 'Notifications')}
      buttonClassName="relative grid h-9 w-9 place-items-center rounded-lg text-slate-500 transition hover:bg-slate-100 hover:text-slate-900"
      panelClassName="w-80 sm:w-96"
      trigger={
        <>
          <Bell className="h-5 w-5" aria-hidden="true" />
          {unread > 0 && (
            <span className="absolute -end-0.5 -top-0.5 grid min-w-[1.1rem] place-items-center rounded-full bg-accent-3-600 px-1 text-[10px] font-semibold leading-4 text-white ring-2 ring-surface" aria-hidden="true">
              {unread > 9 ? '9+' : unread}
            </span>
          )}
        </>
      }
    >
      {({ close }) => <BellPanel close={close} />}
    </Dropdown>
  );
}

function BellPanel({ close }) {
  const { t, relativeTime } = useI18n();
  const { user } = useAuth();
  const navigate = useNavigate();
  const latest = useAsync((signal) => notificationApi.list({ size: 6, signal }), []);
  const rows = latest.data?.content ?? [];
  const anyUnread = rows.some((row) => !row.read);

  const open = async (notification) => {
    close();
    const target = notificationTarget(notification, user);
    if (!notification.read) {
      try {
        await notificationApi.markRead(notification.id);
      } catch {
        // Not being able to mark it read must not stop the person from going where it points.
      }
      refreshUnread();
    }
    if (target) navigate(target);
    else navigate('/app/notifications');
  };

  const readAll = async () => {
    try {
      await notificationApi.markAllRead();
    } finally {
      refreshUnread();
      latest.reload();
    }
  };

  return (
    <div role="none">
      <div className="flex items-center justify-between gap-2 px-3 pb-1 pt-2">
        <p className="text-sm font-semibold text-slate-900">{t('topbar.notifications', 'Notifications')}</p>
        {anyUnread && (
          <button type="button" onClick={readAll} className="inline-flex items-center gap-1 text-xs font-medium text-primary-700 hover:underline dark:text-primary-300">
            <CheckCheck className="h-3.5 w-3.5" aria-hidden="true" />
            {t('notifications.markAllRead', 'Mark all read')}
          </button>
        )}
      </div>
      {latest.error ? (
        <p className="px-3 py-6 text-center text-sm text-slate-500">{t('notifications.loadFailed', 'Notifications could not be loaded.')}</p>
      ) : latest.data === null ? (
        <div className="space-y-2 px-3 py-2" aria-busy="true">
          <Skeleton className="h-10 w-full" />
          <Skeleton className="h-10 w-full" />
        </div>
      ) : rows.length === 0 ? (
        <p className="px-3 py-6 text-center text-sm text-slate-500">{t('topbar.noNotifications', 'You are all caught up.')}</p>
      ) : (
        <ul className="mt-1">
          {rows.map((entry) => {
            const { icon: Icon, box } = styleOf(entry.type);
            return (
              <li key={entry.id}>
                <button
                  type="button"
                  onClick={() => open(entry)}
                  role="menuitem"
                  className="flex w-full gap-3 rounded-lg px-3 py-2.5 text-start transition hover:bg-slate-50"
                >
                  <span className={cn('mt-0.5 grid h-8 w-8 shrink-0 place-items-center rounded-lg', box)}>
                    <Icon className="h-4 w-4" aria-hidden="true" />
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className={cn('block truncate text-sm text-slate-900', entry.read ? 'font-normal' : 'font-semibold')}>{entry.title}</span>
                    <span className="block truncate text-xs text-slate-500">{entry.message}</span>
                    <span className="block text-xs text-slate-400">{relativeTime(entry.createdAt)}</span>
                  </span>
                  {!entry.read && <span className="mt-2 h-2 w-2 shrink-0 rounded-full bg-primary-500" aria-label={t('notifications.unread', 'Unread')} />}
                </button>
              </li>
            );
          })}
        </ul>
      )}
      <div className="mt-1 border-t border-slate-100 p-1.5">
        <Link
          to="/app/notifications"
          onClick={close}
          role="menuitem"
          className="block rounded-lg px-3 py-2 text-center text-sm font-medium text-primary-700 transition hover:bg-primary-50 dark:text-primary-300 dark:hover:bg-primary-500/10"
        >
          {t('notifications.viewAll', 'View all notifications')}
        </Link>
      </div>
    </div>
  );
}
