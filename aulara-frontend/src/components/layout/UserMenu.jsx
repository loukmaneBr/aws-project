import { useNavigate } from 'react-router-dom';
import { ChevronDown, LogOut, Settings } from 'lucide-react';
import { Avatar } from '@/components/ui/Avatar';
import { Dropdown, MenuItem } from '@/components/ui/Dropdown';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { roleLabelOf } from '@/utils/labels';

export function UserMenu() {
  const { t } = useI18n();
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  return (
    <Dropdown
      label={t('topbar.userMenu', 'Account menu')}
      buttonClassName="flex items-center gap-2.5 rounded-lg p-1 ps-1 pe-2 transition hover:bg-slate-100 sm:pe-3"
      panelClassName="w-64"
      trigger={
        <>
          <Avatar name={user.name} size="sm" />
          <span className="hidden min-w-0 text-start sm:block">
            <span className="block max-w-[9rem] truncate text-sm font-semibold leading-tight text-slate-900">{user.name}</span>
            <span className="block text-xs leading-tight text-slate-500">{roleLabelOf(t, user)}</span>
          </span>
          <ChevronDown className="hidden h-4 w-4 text-slate-400 sm:block" aria-hidden="true" />
        </>
      }
    >
      {({ close }) => (
        <div role="none">
          <div className="border-b border-slate-100 px-3 pb-3 pt-2">
            <p className="truncate text-sm font-semibold text-slate-900">{user.name}</p>
            <p className="truncate text-xs text-slate-500">{user.email}</p>
          </div>
          <div className="pt-1.5">
            <MenuItem
              icon={Settings}
              onClick={() => {
                navigate('/app/settings');
                close();
              }}
            >
              {t('nav.settings', 'Settings')}
            </MenuItem>
            <MenuItem icon={LogOut} tone="danger" onClick={logout}>
              {t('nav.logout', 'Log out')}
            </MenuItem>
          </div>
        </div>
      )}
    </Dropdown>
  );
}
