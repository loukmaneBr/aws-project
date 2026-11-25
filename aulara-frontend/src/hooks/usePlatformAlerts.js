import { useEffect, useSyncExternalStore } from 'react';
import { platformConsoleApi } from '@/api/platformConsoleApi';

/**
 * What needs the platform owner's attention, shared by everything that shows it (the bell, the notifications page) so one request
 * serves them all. The backend has no notification inbox for the platform operator (the school notification endpoints refuse its
 * token); what it has is `GET /api/platform/stats`, whose `alerts` list is worked out each time it is asked — past-due
 * subscriptions, suspended schools, signups waiting for a decision, trials ending, requests to leave — plus the counters of the
 * queues. There is no read state and no history, so "unread" does not exist here: every current alert counts. While at least one
 * component uses it the stats are refreshed every minute and whenever the tab becomes visible.
 */
const POLL_MS = 60_000;
let snapshot = { stats: null, error: null, loading: true };
const listeners = new Set();
let timer = null;
let inFlight = false;

const publish = (next) => {
  snapshot = next;
  listeners.forEach((listener) => listener());
};

export async function refreshPlatformAlerts() {
  if (inFlight) return;
  inFlight = true;
  try {
    publish({ stats: await platformConsoleApi.stats(), error: null, loading: false });
  } catch (error) {
    // Keep the last good answer on screen; show the error only when there is nothing to show.
    publish({ stats: snapshot.stats, error, loading: false });
  } finally {
    inFlight = false;
  }
}

const onVisible = () => {
  if (document.visibilityState === 'visible') refreshPlatformAlerts();
};

function subscribe(listener) {
  listeners.add(listener);
  if (listeners.size === 1) {
    refreshPlatformAlerts();
    timer = setInterval(refreshPlatformAlerts, POLL_MS);
    document.addEventListener('visibilitychange', onVisible);
  }
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      clearInterval(timer);
      timer = null;
      document.removeEventListener('visibilitychange', onVisible);
      snapshot = { stats: null, error: null, loading: true };
    }
  };
}

const SEVERITY_ORDER = { danger: 0, warning: 1, info: 2 };

/**
 * The entries the page shows: every alert the server lists, plus one for the signups that have not confirmed their email (the
 * server only reports them as a counter). Most serious first, then the oldest first (it has waited longest).
 */
export function platformAlertItems(stats) {
  if (!stats) return [];
  const items = (stats.alerts ?? []).map((alert, index) => ({
    key: `${alert.kind}-${alert.organizationId}-${index}`,
    kind: alert.kind,
    severity: alert.severity,
    organizationId: alert.organizationId,
    slug: alert.slug,
    message: alert.message,
    since: alert.since,
  }));
  if (stats.unverifiedSignups > 0) {
    items.push({ key: 'UNVERIFIED_SIGNUPS', kind: 'UNVERIFIED_SIGNUPS', severity: 'info', count: stats.unverifiedSignups });
  }
  return items.sort((a, b) => (SEVERITY_ORDER[a.severity] ?? 3) - (SEVERITY_ORDER[b.severity] ?? 3) || String(a.since ?? '').localeCompare(String(b.since ?? '')));
}

export function usePlatformAlerts() {
  const value = useSyncExternalStore(subscribe, () => snapshot);
  useEffect(() => {
    refreshPlatformAlerts();
  }, []);
  return { ...value, items: platformAlertItems(value.stats) };
}
