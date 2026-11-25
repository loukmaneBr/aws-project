import { useState } from 'react';
import { DatabaseZap, School } from 'lucide-react';
import { DataSettingsTab } from '@/components/settings/DataSettingsTab';
import { SchoolSettingsTab } from '@/components/settings/SchoolSettingsTab';
import { PageHeader } from '@/components/ui/PageHeader';
import { TabPanel, Tabs } from '@/components/ui/Tabs';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { isOwner } from '@/utils/permissions';

/**
 * The school's own organization, for the owner and the administrators (it used to be tabs of Settings): its details, branding and public
 * listing, and — for the owner alone — taking the data out or asking to leave. Branches, people, plan and billing have their own pages.
 */
export default function OrganizationPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const tabs = [
    { id: 'profile', label: t('organization.profile', 'Details, branding and listing'), icon: School },
    ...(isOwner(user) ? [{ id: 'data', label: t('settings.tab.data', 'Data & exit'), icon: DatabaseZap }] : []),
  ];
  const [tab, setTab] = useState('profile');

  return (
    <>
      <PageHeader title={t('nav.organization', 'Organization')} description={t('organization.hint', "Your school's details, colours and logo, whether it is listed publicly, and — for the owner — the data and the exit.")} />
      {tabs.length > 1 && <Tabs className="mb-6" label={t('nav.organization', 'Organization')} value={tab} onChange={setTab} tabs={tabs} />}
      <TabPanel id="profile" value={tab}><SchoolSettingsTab /></TabPanel>
      {isOwner(user) && <TabPanel id="data" value={tab}><DataSettingsTab /></TabPanel>}
    </>
  );
}
