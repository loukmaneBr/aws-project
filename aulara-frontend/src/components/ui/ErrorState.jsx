import { Lock, TriangleAlert, WifiOff } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { useI18n } from '@/hooks/useI18n';

/**
 * What a screen shows when its API call failed: a heading that says what happened (offline, not found, a server fault, or that the screen could not load), then the server's own message or a plain next step. An unreachable server gets its own (translated) message; anything
 * else shows the backend's own `message` (it is written to be safe to display). `onRetry` adds a "Try again" button.
 * A 403 is not a failure to retry: the person's role or capabilities do not allow it, so it gets the same "Not available to your
 * account" state the screens show when they know that up front (and no retry button).
 */
export function ErrorState({ error, onRetry, title, className }) {
  const { t } = useI18n();
  const offline = Boolean(error?.isNetwork);
  const forbidden = Boolean(error?.isForbidden) && !error?.isSubscriptionLocked;
  const server = (error?.status ?? 0) >= 500;
  // Say what happened: unreachable, not found, a server fault, or (the default) that this screen could not be loaded.
  const heading = offline
    ? t('error.titleOffline', 'You are offline')
    : error?.isNotFound
      ? t('error.titleNotFound', 'We could not find that')
      : server
        ? t('error.titleServer', 'Aulara had a problem')
        : t('error.titleLoad', 'We could not load this');
  return (
    <div role="alert">
      <EmptyState
        className={className}
        icon={offline ? WifiOff : forbidden ? Lock : TriangleAlert}
        tone={forbidden ? 'neutral' : 'danger'}
        title={forbidden ? t('error.notAllowed', 'Not available to your account') : (title ?? heading)}
        description={offline ? t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.') : (error?.message || t('error.hint', 'Try again in a moment. If it keeps happening, tell your school administrator.'))}
        action={
          onRetry && !forbidden && (
            <Button variant="outline" onClick={onRetry}>
              {t('common.retry', 'Try again')}
            </Button>
          )
        }
      />
    </div>
  );
}
