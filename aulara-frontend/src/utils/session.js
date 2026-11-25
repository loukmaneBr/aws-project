import { PLATFORM_SLUG } from '@/utils/constants';

/**
 * Helpers for the stored session. The calls themselves live in `api/authApi.js` (school accounts) and `api/platformAuthApi.js`
 * (the platform operator, who signs in separately and gets a token with no refresh token).
 */

/** The backend's roles, mapped to the roles the app's screens are built for. */
export const ROLE_MAP = {
  OWNER: 'school_admin',
  ORG_ADMIN: 'school_admin',
  BRANCH_MANAGER: 'school_admin',
  STAFF: 'school_admin',
  TEACHER: 'teacher',
  STUDENT: 'student',
  PARENT: 'parent',
  PLATFORM_ADMIN: 'super_admin',
};

/** The claims of a JWT (no verification — the server verifies; this only reads `exp`, `role`, `sub`). */
export function decodeJwt(token) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const json = decodeURIComponent(
      atob(payload.padEnd(Math.ceil(payload.length / 4) * 4, '='))
        .split('')
        .map((char) => `%${char.charCodeAt(0).toString(16).padStart(2, '0')}`)
        .join(''),
    );
    return JSON.parse(json);
  } catch {
    return {};
  }
}

/** Turns an `AuthResponse` (login / refresh) into the session the app stores. */
export function toSession(response, { schoolSlug }) {
  const claims = decodeJwt(response.token);
  const platform = schoolSlug === PLATFORM_SLUG;
  const expiresAt = response.expiresInSeconds ? Date.now() + response.expiresInSeconds * 1000 : (claims.exp ?? 0) * 1000;
  return {
    kind: platform ? 'platform' : 'tenant',
    schoolSlug,
    token: response.token,
    refreshToken: response.refreshToken ?? null,
    expiresAt,
    role: response.role ?? claims.role ?? (platform ? 'PLATFORM_ADMIN' : null),
    userId: response.userId ?? null,
    email: claims.sub && claims.sub.includes('@') ? claims.sub : null,
  };
}
