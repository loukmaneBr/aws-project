import { useEffect, useSyncExternalStore } from 'react';
import { notificationApi } from '@/api/notificationApi';

/**
 * The signed-in person's unread notification count, shared by everything that shows it (the bell, the inbox page) so marking
 * one read updates every place at once. While at least one component is using it the count is refreshed every minute and
 * whenever the tab becomes visible again; `refreshUnread()` forces a refresh after an action. Without a session it is null.
 */
const POLL_MS = 60_000;
let count = null;
let listeners = new Set();
let timer = null;
let inFlight = false;

const emit = () => listeners.forEach((listener) => listener());

export async function refreshUnread() {
  if (inFlight) return;
  inFlight = true;
  try {
    const result = await notificationApi.unreadCount();
    count = typeof result?.unread === 'number' ? result.unread : 0;
  } catch {
    // The bell must never break the page: keep the last known count.
  } finally {
    inFlight = false;
    emit();
  }
}

const onVisible = () => {
  if (document.visibilityState === 'visible') refreshUnread();
};

function subscribe(listener) {
  listeners.add(listener);
  if (listeners.size === 1) {
    refreshUnread();
    timer = setInterval(refreshUnread, POLL_MS);
    document.addEventListener('visibilitychange', onVisible);
  }
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      clearInterval(timer);
      timer = null;
      document.removeEventListener('visibilitychange', onVisible);
      count = null;
    }
  };
}

export function useUnreadCount() {
  const value = useSyncExternalStore(subscribe, () => count);
  // A new sign-in starts from a fresh count.
  useEffect(() => {
    refreshUnread();
  }, []);
  return value;
}
