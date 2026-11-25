import { useState } from 'react';
import { Bell, Globe, SunMoon, UserRound } from 'lucide-react';
import { NotificationsSettingsTab } from '@/components/settings/NotificationsSettingsTab';
import { PageHeader } from '@/components/ui/PageHeader';
import { TabPanel, Tabs } from '@/components/ui/Tabs';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { AppearanceTab, LanguageTab, ProfileTab } from './PersonalSettings';

/**
 * Settings are the person's own: their profile and password, how they are notified, their language and appearance (EN / FR / AR with RTL).
 * The school itself is managed elsewhere — Organization (details, branding, public listing, data and exit), Branches, Billing (the school's plan
 * with Aulara) and the Audit log — each its own page in the sidebar. Everything here reads and writes the real API.
 */
export default function SettingsPage() {
  const { t } = useI18n();
  const { user } = useAuth();

  const tabs = [
    { id: 'profile', label: t('settings.tab.profile', 'My profile'), icon: UserRound },
    // A platform operator belongs to no school and so has no notification inbox or channels.
    ...(user.role === 'super_admin' ? [] : [{ id: 'notifications', label: t('settings.tab.notifications', 'Notifications'), icon: Bell }]),
    { id: 'language', label: t('settings.tab.language', 'Language'), icon: Globe },
    { id: 'appearance', label: t('settings.tab.appearance', 'Appearance'), icon: SunMoon },
  ];
  const [tab, setTab] = useState('profile');

  return (
    <>
      <PageHeader title={t('nav.settings', 'Settings')} description={t('settings.subtitlePersonal', 'Your profile and password, how you are notified, your language and appearance.')} />
      <Tabs className="mb-6" label={t('nav.settings', 'Settings')} value={tab} onChange={setTab} tabs={tabs} />
      {user.role !== 'super_admin' && <TabPanel id="notifications" value={tab}><NotificationsSettingsTab /></TabPanel>}
      <TabPanel id="language" value={tab}><LanguageTab /></TabPanel>
      <TabPanel id="appearance" value={tab}><AppearanceTab /></TabPanel>
      <TabPanel id="profile" value={tab}><ProfileTab /></TabPanel>
    </>
  );
}
