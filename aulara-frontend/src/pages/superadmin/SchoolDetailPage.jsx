import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, ExternalLink, History, Layers, LifeBuoy, Palette, RefreshCw, Wallet } from 'lucide-react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { SchoolActivityTab } from '@/components/superadmin/SchoolActivityTab';
import { SchoolBillingTab } from '@/components/superadmin/SchoolBillingTab';
import { SchoolLifecycleTab } from '@/components/superadmin/SchoolLifecycleTab';
import { SchoolOverviewTab } from '@/components/superadmin/SchoolOverviewTab';
import { SchoolProfileTab } from '@/components/superadmin/SchoolProfileTab';
import { SchoolStatusBadge } from '@/components/superadmin/platformUi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Button } from '@/components/ui/Button';
import { PageHeader } from '@/components/ui/PageHeader';
import { TabPanel, Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';

/** One school as the platform operator sees it: overview, profile and branding, plan and billing, lifecycle, activity. */
export default function SchoolDetailPage() {
  const { id } = useParams();
  const { t } = useI18n();
  const [tab, setTab] = useState('overview');
  const state = useAsync((signal) => platformConsoleApi.overview(id, { signal }), [id]);
  const overview = state.data;

  const tabs = [
    { id: 'overview', label: t('school.tab.overview', 'Overview'), icon: Layers },
    { id: 'profile', label: t('school.tab.profile', 'Profile & branding'), icon: Palette },
    { id: 'billing', label: t('school.tab.billing', 'Plan & billing'), icon: Wallet },
    { id: 'lifecycle', label: t('school.tab.lifecycle', 'Lifecycle & support'), icon: LifeBuoy },
    { id: 'activity', label: t('school.tab.activity', 'Activity'), icon: History },
  ];

  const org = overview?.organization;
  return (
    <>
      <PageHeader
        title={org ? org.name : t('school.loading', 'School')}
        description={
          org ? (
            <span className="inline-flex flex-wrap items-center gap-2">
              <SchoolStatusBadge status={org.status} />
              <span dir="ltr">{org.slug}</span>
            </span>
          ) : undefined
        }
        actions={
          <>
            <Button variant="outline" icon={ArrowLeft} to="/app/schools">
              {t('schools.title', 'Schools')}
            </Button>
            {org?.publicListed && !org.directoryBlocked && (
              <Button variant="outline" icon={ExternalLink} to={`/schools/${org.slug}`}>
                {t('school.publicPage', 'Public page')}
              </Button>
            )}
            <Button variant="ghost" icon={RefreshCw} onClick={state.reload} aria-label={t('common.refresh', 'Refresh')}>
              {t('common.refresh', 'Refresh')}
            </Button>
          </>
        }
      />

      <Tabs tabs={tabs} value={tab} onChange={setTab} label={t('school.tabs', 'School sections')} className="mb-6" />

      <AsyncView state={state} rows={5} rowClassName="h-24 w-full">
        {(data) => (
          <>
            <TabPanel id="overview" value={tab}>
              <SchoolOverviewTab overview={data} onOpenTab={setTab} />
            </TabPanel>
            <TabPanel id="profile" value={tab}>
              <SchoolProfileTab overview={data} onChanged={state.reload} />
            </TabPanel>
            <TabPanel id="billing" value={tab}>
              <SchoolBillingTab overview={data} onChanged={state.reload} />
            </TabPanel>
            <TabPanel id="lifecycle" value={tab}>
              <SchoolLifecycleTab overview={data} onChanged={state.reload} />
            </TabPanel>
            <TabPanel id="activity" value={tab}>
              <SchoolActivityTab organizationId={data.organization.id} />
            </TabPanel>
          </>
        )}
      </AsyncView>
      {!overview && !state.error && !state.loading && (
        <p className="text-sm text-slate-500">
          <Link to="/app/schools" className="text-primary-700 underline">
            {t('schools.title', 'Schools')}
          </Link>
        </p>
      )}
    </>
  );
}
