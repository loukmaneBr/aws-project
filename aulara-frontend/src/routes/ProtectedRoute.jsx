import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { Building2 } from 'lucide-react';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';
import { PLATFORM_SLUG } from '@/utils/constants';
import { hasCapability } from '@/utils/permissions';

/**
 * Role-based route guard. Not signed in → /login (remembering where you were going).
 * Signed in with the wrong role → back to your dashboard.
 * Use as a layout route: <Route element={<ProtectedRoute roles={[...]} />}> … </Route>
 *
 * `roles` are the screen roles (school_admin, teacher, …); `apiRoles` narrows to the backend's own roles (OWNER, ORG_ADMIN,
 * BRANCH_MANAGER, STAFF, …) for pages a whole screen role should not reach, e.g. the people page (owner and administrator only).
 * `capability` additionally asks for a delegated capability (owners and administrators hold every one), e.g. MANAGE_ENROLLMENTS.
 * `capabilityFor` asks for capabilities of ONE backend role only — `{ TEACHER: ['VIEW_FINANCE', 'RECORD_PAYMENT'] }` lets a teacher in with any of
 * them, while the staff roles keep the screen's own "not available" state when they lack them.
 */
export function ProtectedRoute({ roles, apiRoles, capability, capabilityFor }) {
  const { user, isRestoring, endedKind } = useAuth();
  const location = useLocation();
  if (isRestoring) return <RestoringSession />;
  // The platform operator whose token ran out goes back to the PLATFORM sign-in (a school's people go to the ordinary one).
  if (!user) return <Navigate to={endedKind === 'platform' ? `/login?school=${PLATFORM_SLUG}` : '/login'} state={{ from: location.pathname }} replace />;
  if (roles && !roles.includes(user.role)) return <Navigate to="/app" replace />;
  if (apiRoles && !apiRoles.includes(user.apiRole)) return <Navigate to="/app" replace />;
  if (capability && !hasCapability(user, capability)) return <Navigate to="/app" replace />;
  const needed = capabilityFor?.[user.apiRole];
  if (needed && ![].concat(needed).some((entry) => hasCapability(user, entry))) return <Navigate to="/app" replace />;
  return <Outlet />;
}

/** Login / forgot-password are for guests: signed-in users go straight to the app. */
export function GuestRoute() {
  const { user, isRestoring } = useAuth();
  if (isRestoring) return <RestoringSession />;
  if (user) return <Navigate to="/app" replace />;
  return <Outlet />;
}

/** Shown for a moment on reload while a stored session is checked — so a signed-in user is never bounced to /login. */
function RestoringSession() {
  const { t } = useI18n();
  return (
    <div className="grid min-h-screen place-items-center bg-surface-muted" role="status">
      <div className="text-center">
        <span className="mx-auto block h-9 w-9 animate-spin rounded-full border-4 border-primary-500 border-t-transparent" aria-hidden="true" />
        <p className="mt-4 text-sm text-slate-600">{t('common.loading', 'Loading')}…</p>
      </div>
    </div>
  );
}

/** School-level pages need a school. The platform operator belongs to none (and can only reach platform pages), so it is told so. */
export function RequireSchool() {
  const { t } = useI18n();
  const { currentSchoolId } = useTenant();
  if (currentSchoolId) return <Outlet />;
  return (
    <Card className="mx-auto mt-8 max-w-xl">
      <EmptyState
        icon={Building2}
        title={t('tenant.noSchoolTitle', 'This section belongs to a school')}
        description={t('tenant.noSchoolBody', 'The platform account is not part of a school, so there is nothing to show here. Sign in with a school account to see it.')}
      />
    </Card>
  );
}
