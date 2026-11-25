import { Menu } from 'lucide-react';
import { DarkModeToggle } from '@/components/common/DarkModeToggle';
import { LanguageSwitcher } from '@/components/common/LanguageSwitcher';
import { IconButton } from '@/components/ui/Button';
import { ChildSwitcher } from './ChildSwitcher';
import { NotificationsMenu } from './NotificationsMenu';
import { UserMenu } from './UserMenu';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { ROLES } from '@/utils/constants';

export function Topbar({ onMenu, menuOpen }) {
  const { t } = useI18n();
  const { user } = useAuth();

  return (
    <header className="sticky top-0 z-20 flex h-16 items-center gap-3 border-b border-slate-100 bg-surface/90 px-4 backdrop-blur sm:px-6 lg:px-8 print:hidden">
      <IconButton
        label={t('nav.openMenu', 'Open menu')}
        icon={Menu}
        onClick={onMenu}
        className="-ms-2 lg:hidden"
        aria-expanded={menuOpen}
        aria-controls="app-sidebar"
      />
      <div className="min-w-0 flex-1 sm:flex-none">
        {user.role === ROLES.PARENT && <ChildSwitcher />}
      </div>
      <div className="ms-auto flex items-center gap-1 sm:gap-2">
        <DarkModeToggle />
        <LanguageSwitcher variant="menu" />
        <NotificationsMenu />
        <UserMenu />
      </div>
    </header>
  );
}
