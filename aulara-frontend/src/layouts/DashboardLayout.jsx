import { useEffect, useState } from 'react';
import { Outlet, useLocation } from 'react-router-dom';
import { Sidebar } from '@/components/layout/Sidebar';
import { SuspendedNotice } from '@/components/layout/SuspendedNotice';
import { Topbar } from '@/components/layout/Topbar';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useSchoolTheme } from '@/hooks/useSchoolTheme';
import { useTenant } from '@/hooks/useTenant';
import { ROLES } from '@/utils/constants';

/** Authenticated shell: sidebar (drawer on mobile) + sticky top bar + routed page. */
export default function DashboardLayout() {
  const { t } = useI18n();
  const { user } = useAuth();
  const { currentSchool } = useTenant();
  useSchoolTheme(currentSchool); // the school's colour replaces "primary" for the whole app shell
  const location = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);

  useEffect(() => setMenuOpen(false), [location.pathname]);
  useEffect(() => {
    if (!menuOpen) return undefined;
    const onKey = (event) => event.key === 'Escape' && setMenuOpen(false);
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [menuOpen]);

  const suspended = user.role !== ROLES.SUPER_ADMIN && currentSchool?.status === 'SUSPENDED';

  return (
    <div className="min-h-screen bg-surface-muted">
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:fixed focus:start-4 focus:top-4 focus:z-[70] focus:rounded-lg focus:bg-surface focus:px-4 focus:py-2 focus:text-sm focus:font-semibold focus:text-primary-700 focus:shadow-soft-lg dark:focus:text-primary-300"
      >
        {t('nav.skipToContent', 'Skip to content')}
      </a>
      <Sidebar open={menuOpen} onClose={() => setMenuOpen(false)} />
      <div className="lg:ps-72">
        <Topbar onMenu={() => setMenuOpen(true)} menuOpen={menuOpen} />
        <main id="main" tabIndex={-1} className="px-4 py-6 outline-none sm:px-6 lg:px-8 lg:py-8">
          <div className="mx-auto max-w-7xl">{suspended ? <SuspendedNotice /> : <Outlet />}</div>
        </main>
      </div>
    </div>
  );
}
