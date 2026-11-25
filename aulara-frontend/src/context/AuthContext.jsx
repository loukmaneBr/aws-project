import { createContext, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { onSessionExpired, setAuthToken, setCapabilityRefresher, setTokenRefresher } from '@/api/client';
import { authApi } from '@/api/authApi';
import { platformAuthApi } from '@/api/platformAuthApi';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { PLATFORM_SLUG, STORAGE_KEYS } from '@/utils/constants';
import { decodeJwt, ROLE_MAP, toSession } from '@/utils/session';
import { readStorage, writeStorage } from '@/utils/storage';

export const AuthContext = createContext(null);

const REFRESH_MARGIN_MS = 60_000;

/** The stored session, or null. (Older builds stored a mock account id here — that is not JSON, so it is dropped.) */
function readSession() {
  try {
    const stored = JSON.parse(readStorage(STORAGE_KEYS.session) ?? 'null');
    return stored && typeof stored === 'object' && stored.token ? stored : null;
  } catch {
    return null;
  }
}

/** A readable name from an email's local part ("ops.lead@x" → "Ops lead"), for a login that has no profile name. */
function nameFromEmail(email) {
  const local = String(email ?? '').split('@')[0].replace(/[._-]+/g, ' ').trim();
  return local ? local.charAt(0).toUpperCase() + local.slice(1) : String(email ?? '');
}

/** The signed-in user's profile: the API's `/me` for a school account; the platform operator has none, only its token. */
async function loadProfile(session) {
  if (session.kind === 'platform') {
    return { id: null, name: null, email: session.email, phone: null, role: 'PLATFORM_ADMIN', status: 'ACTIVE' };
  }
  return authApi.me();
}

/**
 * The signed-in person, built only from what the backend says — nothing is looked up in sample data, nothing is defaulted:
 *   • GET /api/users/me for a school account (every field it returns is kept: name, email, phone, status, and the role-specific
 *     profile — children of a parent, subject area of a teacher, guardians of a student);
 *   • the access token's `org` claim for the school (organization id) the account belongs to;
 *   • for the platform operator, who has no profile record, only its own token and login email.
 * `apiRole` is the backend's role; `role` is the screen group it maps to (see ROLE_MAP), used by the router and the menu.
 * `capabilities` and `branchIds` are listed by the API only for BRANCH_MANAGER, STAFF and TEACHER accounts (empty `branchIds`
 * means the whole school, empty `capabilities` nothing delegated); owners and administrators hold everything implicitly — ask
 * utils/permissions.js, never test these fields directly.
 */
function toUser(session, profile) {
  const platform = session.kind === 'platform';
  const apiRole = profile.role ?? session.role;
  const organizationId = platform ? null : Number(decodeJwt(session.token).org) || null;
  return {
    ...profile,
    id: profile.id ?? null,
    apiUserId: profile.id,
    apiRole,
    role: ROLE_MAP[apiRole],
    name: profile.name ?? (platform ? nameFromEmail(profile.email ?? session.email) : profile.email),
    email: profile.email ?? session.email,
    phone: profile.phone ?? null,
    organizationId,
    schoolSlug: platform ? null : session.schoolSlug,
    capabilities: apiRole === 'TEACHER' ? [] : profile.capabilities ?? [], // business rule: a teacher holds none (see utils/permissions.js)
    branchIds: profile.branchIds ?? [],
  };
}

/**
 * Real authentication, against the backend.
 *
 *  • `login({ email, password, schoolSlug })` — a school login names the school (`organizationSlug`); the platform
 *    operator (Super Admin) uses `PLATFORM_SLUG`. Rejections arrive as an ApiError (401 = wrong credentials, and the
 *    same answer for an unknown or suspended school).
 *  • The session (access token 1 h + rotating refresh token) is kept in localStorage so a reload stays signed in — the
 *    usual single-page-app trade-off (readable by any script on the page; httpOnly cookies would need a backend change).
 *  • The access token is refreshed just before it expires, and once on any 401; if that fails the session is over:
 *    the user is signed out with a message. Refreshes are single-flight, because each one rotates the refresh token.
 *  • `status`: 'restoring' (checking a stored session on load) → 'authenticated' | 'anonymous'.
 */
export function AuthProvider({ children }) {
  const { t } = useI18n();
  const toast = useToast();
  const [session, setSession] = useState(readSession);
  const [profile, setProfile] = useState(null);
  const [status, setStatus] = useState(() => (readSession() ? 'restoring' : 'anonymous'));
  const sessionRef = useRef(session);
  const refreshing = useRef(null);
  const lastRefusal = useRef(null); // why the last refresh was refused (to word the sign-out message)
  const profileRef = useRef(null); // the profile `/api/users/me` last answered, for the early-refresh check
  const lastEarlyRefresh = useRef(0);
  const [retries, setRetries] = useState(0); // grows when a scheduled refresh failed for a passing reason
  const [endedKind, setEndedKind] = useState(null); // the kind of session that just ended by itself ('platform' sends the operator back to the platform sign-in)

  const persist = useCallback((next) => {
    sessionRef.current = next;
    setSession(next);
    writeStorage(STORAGE_KEYS.session, next ? JSON.stringify(next) : null);
    setAuthToken(next?.token ?? null);
  }, []);

  const clear = useCallback(() => {
    persist(null);
    setProfile(null);
    setStatus('anonymous');
  }, [persist]);

  /**
   * One refresh at a time — in this tab (the ref) and across tabs (a Web Lock): the refresh token rotates, so a second refresh with
   * the token the first one just used looks like theft to the server and ends the session. Inside the lock the stored session is
   * read again: if another tab already rotated the token, this tab adopts that session instead of refreshing.
   *
   * Resolves with the new access token, or null when the session is over (a refresh_invalid / refresh_expired / refresh_reused /
   * refresh_revoked 401, or any other refusal from the server). It THROWS when it could not tell — offline, a busy server, 429 —
   * so the person is not signed out for a passing problem.
   */
  const refreshSession = useCallback(() => {
    if (refreshing.current) return refreshing.current;
    const current = sessionRef.current;
    if (!current || current.kind !== 'tenant' || !current.refreshToken) return Promise.resolve(null);
    const renew = async () => {
      const stored = readSession();
      if (stored?.refreshToken && stored.refreshToken !== current.refreshToken) {
        persist(stored);
        return stored.token;
      }
      try {
        const response = await authApi.refresh({ refreshToken: current.refreshToken });
        const next = toSession(response, { schoolSlug: current.schoolSlug });
        persist({ ...next, email: current.email });
        return next.token;
      } catch (error) {
        const refused = error?.status >= 400 && error.status < 500 && error.status !== 429;
        if (refused) {
          lastRefusal.current = error;
          return null;
        }
        throw error;
      }
    };
    refreshing.current = (typeof navigator !== 'undefined' && navigator.locks ? navigator.locks.request('aulara.refresh-session', renew) : renew()).finally(() => {
      refreshing.current = null;
    });
    return refreshing.current;
  }, [persist]);

  /**
   * A 403 about a capability came back although `/api/users/me` already lists it: the access token in use was issued before the grant,
   * so one early renewal (a token carries the capabilities as of its issue) lets the repeated call through. True when the token was
   * renewed. Only for a capability the profile lists; at most once every 30 s, so a 403 that renewing does not fix cannot start a loop.
   */
  const earlyRefresh = useCallback(
    async (needed) => {
      const current = sessionRef.current;
      const profile = profileRef.current;
      if (!current || current.kind !== 'tenant' || !profile) return false;
      if (profile.role === 'TEACHER') return false; // a teacher holds no capability (business rule)
      if (!needed.some((capability) => (profile.capabilities ?? []).includes(capability))) return false;
      if (Date.now() - lastEarlyRefresh.current < 30_000) return false;
      lastEarlyRefresh.current = Date.now();
      const token = await refreshSession();
      if (!token) return false;
      loadProfile(sessionRef.current).then(setProfile, () => {});
      return true;
    },
    [refreshSession],
  );

  const expire = useCallback(
    (error) => {
      if (!sessionRef.current) return;
      const reason = error ?? lastRefusal.current;
      lastRefusal.current = null;
      // The platform token has no refresh token: a 401 means its 24 hours are over (or it was revoked), and the way back is the platform sign-in.
      setEndedKind(sessionRef.current.kind);
      clear();
      // A lapsed trial is a billing matter, not a failure: say what to do.
      toast.info(
        reason?.isSubscriptionLocked
          ? t('auth.subscriptionLocked', "This center's trial has ended, so access is paused. The owner can still sign in to settle the invoice.")
          : t('auth.sessionExpired', 'Your session ended. Please sign in again.'),
      );
    },
    [clear, toast, t],
  );

  // The session is shared through localStorage: another tab that refreshed, signed in or signed out is followed here.
  useEffect(() => {
    const follow = (event) => {
      if (event.key !== STORAGE_KEYS.session) return;
      const next = readSession();
      if (!next) {
        if (sessionRef.current) {
          sessionRef.current = null;
          setSession(null);
          setProfile(null);
          setStatus('anonymous');
          setAuthToken(null);
        }
        return;
      }
      if (next.token !== sessionRef.current?.token) {
        sessionRef.current = next;
        setSession(next);
        setAuthToken(next.token);
      }
    };
    window.addEventListener('storage', follow);
    return () => window.removeEventListener('storage', follow);
  }, []);

  useEffect(() => {
    setTokenRefresher(refreshSession);
    setCapabilityRefresher(earlyRefresh);
    const unsubscribe = onSessionExpired(expire);
    return () => {
      setTokenRefresher(null);
      setCapabilityRefresher(null);
      unsubscribe();
    };
  }, [refreshSession, earlyRefresh, expire]);

  useEffect(() => {
    profileRef.current = profile;
  }, [profile]);

  // On load: is the stored session still good? (Its access token may have expired while the tab was closed.)
  useEffect(() => {
    const stored = readSession();
    if (!stored) return undefined;
    let cancelled = false;
    (async () => {
      persist(stored);
      try {
        // The access token may have expired while the tab was closed. A refresh that fails for a passing reason lets the load
        // continue (the profile call then decides); only a refused refresh drops the stored session.
        if (stored.expiresAt && stored.expiresAt - Date.now() < 30_000) {
          let renewed = null;
          try {
            renewed = await refreshSession();
          } catch {
            renewed = sessionRef.current?.token ?? null;
          }
          if (!renewed) throw new Error('expired');
        }
        const me = await loadProfile(sessionRef.current);
        if (cancelled) return;
        setProfile(me);
        setStatus('authenticated');
      } catch {
        if (!cancelled) {
          setEndedKind(stored.kind); // a platform token past its 24 hours: back to the platform sign-in
          clear();
        }
      }
    })();
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Renew the access token a minute before `expiresInSeconds` runs out. If the refresh fails for a passing reason (offline, a
  // busy server) the session is kept and the refresh is tried again shortly; only a refused refresh ends it.
  useEffect(() => {
    if (status !== 'authenticated' || session?.kind !== 'tenant' || !session.expiresAt) return undefined;
    const wait = retries > 0 ? 30_000 : Math.max(session.expiresAt - Date.now() - REFRESH_MARGIN_MS, 5_000);
    const timer = setTimeout(async () => {
      try {
        if (!(await refreshSession())) {
          expire();
          return;
        }
        setRetries(0);
        // The role and capabilities come from /me only, so they are read again with every new token: a change an administrator
        // made reaches the screens at this refresh. If /me is unreachable just now, the last known profile stays.
        loadProfile(sessionRef.current).then(setProfile, () => {});
      } catch {
        setRetries((count) => count + 1);
      }
    }, wait);
    return () => clearTimeout(timer);
  }, [status, session?.kind, session?.expiresAt, retries, refreshSession, expire]);

  const login = useCallback(
    async ({ email, password, schoolSlug }) => {
      const response =
        schoolSlug === PLATFORM_SLUG
          ? await platformAuthApi.login({ email: email.trim(), password })
          : await authApi.login({ email: email.trim(), password, organizationSlug: schoolSlug });
      const next = toSession(response, { schoolSlug });
      setEndedKind(null);
      persist({ ...next, email: next.email ?? email.trim().toLowerCase() });
      try {
        setProfile(await loadProfile(sessionRef.current));
        setStatus('authenticated');
      } catch (error) {
        clear();
        throw error;
      }
    },
    [persist, clear],
  );

  /** Re-read the signed-in person's profile (after they edited it), so the header and every screen show the change. */
  const reloadProfile = useCallback(async () => {
    if (!sessionRef.current) return;
    setProfile(await loadProfile(sessionRef.current));
  }, []);

  const logout = useCallback(async () => {
    const current = sessionRef.current;
    // Revoke on the server (the request captures the bearer token now), and sign out locally without waiting for it.
    const revoked = current?.kind === 'tenant' ? authApi.logout({ refreshToken: current.refreshToken }).catch(() => {}) : null;
    clear();
    await revoked;
  }, [clear]);

  const user = useMemo(
    () => (status === 'authenticated' && session && profile ? toUser(session, profile) : null),
    [session, profile, status],
  );

  const value = useMemo(
    () => ({ user, isAuthenticated: Boolean(user), isRestoring: status === 'restoring', status, session, endedKind, login, logout, reloadProfile }),
    [user, status, session, endedKind, login, logout, reloadProfile],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
