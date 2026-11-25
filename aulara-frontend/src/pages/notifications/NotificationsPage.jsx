import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Bell, CheckCheck, ChevronLeft, ChevronRight, Megaphone } from 'lucide-react';
import { notificationApi } from '@/api/notificationApi';
import { NoticeComposer } from '@/components/notifications/NoticeComposer';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { refreshUnread } from '@/hooks/useUnreadCount';
import { cn } from '@/utils/cn';
import { notificationTarget, styleOf } from '@/utils/notifications';
import { isAdminLevel } from '@/utils/permissions';

const PAGE_SIZE = 15;

const DELIVERY_TONE = { SENT: 'success', PENDING: 'warning', FAILED: 'danger', SKIPPED: 'neutral' };

/**
 * Everything the school has told this person (notification-service): their own notifications, newest first, with a filter on
 * the unread ones. Opening one marks it read and goes to what it is about when there is somewhere to go. Owners and
 * administrators can also send a notice from here (the server refuses everyone else). The title and message are written by
 * the server in English.
 */
export default function NotificationsPage() {
  const { t, relativeTime, formatDate } = useI18n();
  const { user } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const canSend = isAdminLevel(user);
  const [view, setView] = useState('all');
  const [page, setPage] = useState(0);
  const [composing, setComposing] = useState(false);
  const notifications = useAsync((signal) => notificationApi.list({ unread: view === 'unread', page, size: PAGE_SIZE, signal }), [view, page]);
  const channelLabels = { EMAIL: t('notifications.channelEmail', 'Email'), PUSH: t('notifications.channelPush', 'Push') };
  const stateLabels = {
    PENDING: t('notifications.statePending', 'pending'),
    SENT: t('notifications.stateSent', 'sent'),
    FAILED: t('notifications.stateFailed', 'not delivered'),
    SKIPPED: t('notifications.stateSkipped', 'skipped'),
  };
  const types = { INFO: t('notifications.typeInfo', 'Information'), WARNING: t('notifications.typeWarning', 'Warning'), ALERT: t('notifications.typeAlert', 'Alert') };

  const changed = () => {
    notifications.reload();
    refreshUnread();
  };
  const open = async (notification) => {
    if (!notification.read) {
      try {
        await notificationApi.markRead(notification.id);
      } catch (failure) {
        toast.error(t('notifications.markFailed', 'Could not mark it read.'), failure.message);
        return;
      }
      changed();
    }
    const target = notificationTarget(notification, user);
    if (target) navigate(target);
  };
  const readAll = async () => {
    try {
      const result = await notificationApi.markAllRead();
      toast.success(t('notifications.allRead', '{count} marked read.', { count: result?.updated ?? 0 }));
    } catch (failure) {
      toast.error(t('notifications.markFailed', 'Could not mark it read.'), failure.message);
    }
    changed();
  };

  const pages = notifications.data ? Math.max(1, notifications.data.totalPages) : 1;

  return (
    <>
      <PageHeader
        title={t('notifications.title', 'Notifications')}
        description={t('notifications.subtitle', 'What the school has told you: absences, changes to sessions, charges, plans and notices.')}
        actions={
          <>
            <Button variant="outline" size="sm" icon={CheckCheck} onClick={readAll}>
              {t('notifications.markAllRead', 'Mark all read')}
            </Button>
            {canSend && (
              <Button size="sm" icon={Megaphone} onClick={() => setComposing(true)}>
                {t('notices.sendNotice', 'Send notice')}
              </Button>
            )}
          </>
        }
      />
      <Tabs
        className="mb-4"
        label={t('notifications.title', 'Notifications')}
        value={view}
        onChange={(next) => {
          setView(next);
          setPage(0);
        }}
        tabs={[
          { id: 'all', label: t('common.all', 'All') },
          { id: 'unread', label: t('notifications.unread', 'Unread') },
        ]}
      />
      <AsyncView state={notifications}>
        {(data) =>
          data.content.length === 0 ? (
            <Card>
              <EmptyState
                icon={Bell}
                title={view === 'unread' ? t('notifications.noUnread', 'Nothing unread') : t('notifications.empty', 'No notifications yet')}
                description={view === 'unread' ? t('topbar.noNotifications', 'You are all caught up.') : t('notifications.emptyHint', 'When something happens that concerns you, it shows up here.')}
              />
            </Card>
          ) : (
            <Card padded={false}>
              <ul className="divide-y divide-slate-100">
                {data.content.map((entry) => {
                  const { icon: Icon, box, badge } = styleOf(entry.type);
                  const target = notificationTarget(entry, user);
                  // Staff (the server sends no delivery status to a parent or a student) see how each outside channel went; the bell itself is always delivered.
                  const deliveries = (entry.sendStatuses ?? []).filter((status) => status.channel !== 'IN_APP');
                  return (
                    <li key={entry.id}>
                      <button
                        type="button"
                        onClick={() => open(entry)}
                        className={cn('flex w-full gap-3 px-4 py-3.5 text-start transition hover:bg-slate-50', !entry.read && 'bg-primary-50/40 dark:bg-primary-500/5')}
                        aria-label={entry.title}
                      >
                        <span className={cn('mt-0.5 grid h-9 w-9 shrink-0 place-items-center rounded-lg', box)}>
                          <Icon className="h-4.5 w-4.5" aria-hidden="true" />
                        </span>
                        <span className="min-w-0 flex-1">
                          <span className="flex flex-wrap items-center gap-2">
                            <span className={cn('text-sm text-slate-900', entry.read ? 'font-medium' : 'font-semibold')}>{entry.title}</span>
                            <Badge tone={badge}>{types[entry.type] ?? entry.type}</Badge>
                            {deliveries.map((status) =>
                              status.channel === 'EMAIL' && status.state === 'FAILED' ? (
                                <Badge key={status.channel} tone="danger">{t('notifications.emailFailed', 'Email not delivered')}</Badge>
                              ) : (
                                <Badge key={status.channel} tone={DELIVERY_TONE[status.state] ?? 'neutral'}>
                                  {t('notifications.delivery', '{channel}: {state}', { channel: channelLabels[status.channel] ?? status.channel, state: stateLabels[status.state] ?? status.state })}
                                </Badge>
                              ),
                            )}
                          </span>
                          <span className="mt-0.5 block text-sm text-slate-600">{entry.message}</span>
                          <span className="mt-1 block text-xs text-slate-400" title={formatDate(entry.createdAt, { day: 'numeric', month: 'long', year: 'numeric', hour: '2-digit', minute: '2-digit' })}>
                            {relativeTime(entry.createdAt)}
                            {target && <span className="ms-2 text-primary-700 dark:text-primary-300">{t('notifications.open', 'Open')}</span>}
                          </span>
                        </span>
                        {!entry.read && <span className="mt-2 h-2.5 w-2.5 shrink-0 rounded-full bg-primary-500" aria-label={t('notifications.unread', 'Unread')} />}
                      </button>
                    </li>
                  );
                })}
              </ul>
              <div className="flex items-center justify-between gap-3 border-t border-slate-100 px-4 py-3 text-sm text-slate-600">
                <span>{t('notifications.count', '{count} notification(s)', { count: data.totalElements })}</span>
                <div className="flex items-center gap-2">
                  <Button size="sm" variant="outline" icon={ChevronLeft} disabled={page === 0} onClick={() => setPage((current) => current - 1)} aria-label={t('common.previous', 'Previous')} />
                  <span>{t('audit.page', 'Page {page} of {pages}', { page: page + 1, pages })}</span>
                  <Button size="sm" variant="outline" icon={ChevronRight} disabled={page + 1 >= pages} onClick={() => setPage((current) => current + 1)} aria-label={t('common.next', 'Next')} />
                </div>
              </div>
            </Card>
          )
        }
      </AsyncView>

      {canSend && (
        <Modal key={`compose-${composing}`} open={composing} onClose={() => setComposing(false)} title={t('notices.sendNotice', 'Send notice')} description={t('notices.sendHint', 'A notice goes into people’s Notifications. Only owners and administrators can send one.')} size="lg">
          <NoticeComposer
            onSent={(count) => {
              setComposing(false);
              toast.success(t('notices.sent', 'Sent to {count} recipient(s).', { count }));
            }}
          />
        </Modal>
      )}
    </>
  );
}
