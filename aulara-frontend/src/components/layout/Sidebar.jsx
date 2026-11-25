import { NavLink } from 'react-router-dom';
import { LogOut, X } from 'lucide-react';
import { Logo } from '@/components/ui/Logo';
import { SchoolLogo } from '@/components/ui/SchoolLogo';
import { Avatar } from '@/components/ui/Avatar';
import { Skeleton } from '@/components/ui/Skeleton';
import { buildNavigation } from './navConfig';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';
import { useUnreadCount } from '@/hooks/useUnreadCount';
import { cn } from '@/utils/cn';
import { roleLabelOf } from '@/utils/labels';

/** The count of unread notifications beside the Notifications entry (only a school sign-in has an inbox, so only then is the count asked for). */
function UnreadBadge() {
  const { t } = useI18n();
  const unread = useUnreadCount();
  if (!unread) return null;
  return (
    <span className="grid h-5 min-w-5 shrink-0 place-items-center rounded-full bg-accent-3-600 px-1.5 text-xs font-semibold text-white" aria-label={t('nav.unreadCount', '{count} unread', { count: unread })}>
      {unread > 99 ? '99+' : unread}
    </span>
  );
}

/** Role-aware navigation. Off-canvas drawer below `lg`, fixed column above. */
export function Sidebar({ open, onClose }) {
  const { t } = useI18n();
  const { user, logout } = useAuth();
  const { currentSchool, schoolLoading, branchScope } = useTenant();
  // Under the school's name: the branch(es) a branch-scoped person was assigned, otherwise the school's city.
  const place = branchScope.scoped && branchScope.branches.length > 0 ? branchScope.branches.map((branch) => branch.name).join(', ') : currentSchool?.city;
  const sections = buildNavigation(t, user);

  return (
    <>
      <div
        className={cn(
          'fixed inset-0 z-30 bg-scrim/40 backdrop-blur-[2px] transition-opacity lg:hidden print:hidden',
          open ? 'opacity-100' : 'pointer-events-none opacity-0',
        )}
        onClick={onClose}
        aria-hidden="true"
      />
      <aside
        id="app-sidebar"
        aria-label={t('nav.mainNavigation', 'Main navigation')}
        className={cn(
          'fixed inset-y-0 start-0 z-40 flex w-72 flex-col border-e border-slate-100 bg-surface transition-transform duration-300 print:hidden',
          open ? 'translate-x-0' : '-translate-x-full rtl:translate-x-full',
          'lg:translate-x-0 lg:rtl:translate-x-0',
        )}
      >
        <div className="flex h-16 shrink-0 items-center justify-between border-b border-slate-100 px-5">
          <Logo />
          <button
            type="button"
            onClick={onClose}
            aria-label={t('nav.closeMenu', 'Close menu')}
            className="grid h-9 w-9 place-items-center rounded-lg text-slate-500 hover:bg-slate-100 lg:hidden"
          >
            <X className="h-5 w-5" aria-hidden="true" />
          </button>
        </div>

        {schoolLoading && <Skeleton className="mx-4 mt-4 h-[4.25rem] rounded-xl" aria-busy="true" />}
        {currentSchool && (
          <div className="mx-4 mt-4 flex items-center gap-3 rounded-xl bg-primary-50 p-3 dark:bg-primary-500/10">
            <SchoolLogo school={currentSchool} size="md" />
            <div className="min-w-0">
              <p className="truncate text-sm font-semibold text-slate-900">{currentSchool.name}</p>
              <p className="truncate text-xs text-slate-600">{place}</p>
            </div>
          </div>
        )}

        <nav className="flex-1 space-y-6 overflow-y-auto px-4 py-5">
          {sections.map((section) => (
            <div key={section.id}>
              {section.label && <p className="mb-2 px-3 text-sm font-semibold text-slate-600">{section.label}</p>}
              <ul className="space-y-1">
                {section.items.map((entry) => (
                  <li key={entry.to}>
                    <NavLink
                      to={entry.to}
                      end={entry.end}
                      onClick={onClose}
                      className={({ isActive }) =>
                        cn(
                          'flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium transition',
                          isActive ? 'bg-primary-50 text-primary-700 dark:bg-primary-500/10 dark:text-primary-300' : 'text-slate-600 hover:bg-slate-50 hover:text-slate-900',
                        )
                      }
                    >
                      {({ isActive }) => (
                        <>
                          <entry.icon className={cn('h-5 w-5 shrink-0', isActive ? 'text-primary-600 dark:text-primary-400' : 'text-slate-500')} aria-hidden="true" />
                          <span className="min-w-0 flex-1 truncate">{entry.label}</span>
                          {entry.badge === 'unread' && <UnreadBadge />}
                        </>
                      )}
                    </NavLink>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </nav>

        <div className="shrink-0 border-t border-slate-100 p-4">
          <div className="flex items-center gap-3">
            <Avatar name={user.name} size="md" />
            <div className="min-w-0 flex-1">
              <p className="truncate text-sm font-semibold text-slate-900">{user.name}</p>
              <p className="truncate text-xs text-slate-500">{roleLabelOf(t, user)}</p>
            </div>
            <button
              type="button"
              onClick={logout}
              aria-label={t('nav.logout', 'Log out')}
              title={t('nav.logout', 'Log out')}
              className="grid h-9 w-9 shrink-0 place-items-center rounded-lg text-slate-500 transition hover:bg-danger-50 hover:text-danger-700 dark:hover:bg-danger-500/10 dark:hover:text-danger-300"
            >
              <LogOut className="h-5 w-5 rtl:rotate-180" aria-hidden="true" />
            </button>
          </div>
        </div>
      </aside>
    </>
  );
}
