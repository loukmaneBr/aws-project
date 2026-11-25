import { useState } from 'react';
import { Inbox, Repeat, ShieldAlert } from 'lucide-react';
import { AllPlansTab } from '@/components/plans/AllPlansTab';
import { RequestsTab } from '@/components/plans/RequestsTab';
import { UnentitledTab } from '@/components/plans/UnentitledTab';
import { PageHeader } from '@/components/ui/PageHeader';
import { Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { renewalRequestApi } from '@/api/renewalRequestApi';
import { unentitledAttendanceApi } from '@/api/unentitledAttendanceApi';

/**
 * The school's student plans (subscription-service), for owners and administrators: the requests families send, every plan,
 * and the attendance no plan could cover. Starting or renewing ONE student's plan stays on their Fees page.
 */
export default function StudentPlansPage() {
  const { t } = useI18n();
  const [tab, setTab] = useState('requests');
  // The two queues show how many items wait on the tab itself, so a request is not missed.
  const pending = useAsync((signal) => renewalRequestApi.list({ status: 'PENDING', signal }), []);
  const unentitled = useAsync((signal) => unentitledAttendanceApi.queue({ signal }), []);

  return (
    <>
      <PageHeader
        title={t('nav.subscriptions', 'Subscriptions')}
        description={t('studentPlans.hint', 'The requests families send, every plan in the school, and attendance no plan could cover.')}
      />
      <Tabs
        className="mb-6"
        label={t('nav.subscriptions', 'Subscriptions')}
        value={tab}
        onChange={setTab}
        tabs={[
          { id: 'requests', label: t('studentPlans.requests', 'Requests'), icon: Inbox, count: pending.data?.length || undefined },
          { id: 'plans', label: t('studentPlans.plans', 'All plans'), icon: Repeat },
          { id: 'handle', label: t('studentPlans.toHandle', 'To handle'), icon: ShieldAlert, count: unentitled.data?.length || undefined },
        ]}
      />
      {tab === 'requests' && <RequestsTab onChanged={pending.reload} />}
      {tab === 'plans' && <AllPlansTab />}
      {tab === 'handle' && <UnentitledTab onChanged={unentitled.reload} />}
    </>
  );
}
