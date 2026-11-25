import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Ban, Building2, Eye, Plus, RotateCcw } from 'lucide-react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { platformOrganizationApi } from '@/api/platformOrganizationApi';
import { platformPlanApi } from '@/api/platformPlanApi';
import { CreateSchoolModal } from '@/components/superadmin/CreateSchoolModal';
import { SchoolStatusBadge, SubscriptionBadge, UsedOfAllowed } from '@/components/superadmin/platformUi';
import { Button } from '@/components/ui/Button';
import { DataTable } from '@/components/ui/DataTable';
import { ErrorState } from '@/components/ui/ErrorState';
import { Select } from '@/components/ui/Input';
import { ConfirmDialog } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useServerTable } from '@/hooks/useServerTable';
import { useToast } from '@/hooks/useToast';

const PAGE_SIZE = 10;

/** Super Admin: every school on the platform — searched, filtered, sorted and paged by the server. */
export default function SchoolsPage() {
  const { t, formatDate } = useI18n();
  const toast = useToast();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  // The dashboard's queues deep-link here (e.g. ?status=SUSPENDED); the filter starts from the link, then is the user's.
  const [status, setStatus] = useState(() => {
    const linked = params.get('status');
    return ['TRIAL', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'ARCHIVED'].includes(linked) ? linked : '';
  });
  const [band, setBand] = useState('');
  const [listed, setListed] = useState('');
  const [creating, setCreating] = useState(false);
  const [toggling, setToggling] = useState(null); // the school being suspended / reactivated
  const plans = useAsync((signal) => platformPlanApi.catalog({ signal }), []);

  const table = useServerTable((query, signal) => platformConsoleApi.search(query, { signal }), {
    pageSize: PAGE_SIZE,
    initialSort: { key: 'createdAt', dir: 'desc' },
    filters: { status, band, listed },
  });

  useEffect(() => {
    if (params.get('new')) {
      setCreating(true);
      setParams({}, { replace: true });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const bands = (plans.data ?? []).flatMap((plan) => plan.bands ?? []).filter((entry) => entry.active);
  const suspended = toggling?.status === 'SUSPENDED';

  const confirmToggle = async () => {
    const school = toggling;
    setToggling(null);
    try {
      await platformOrganizationApi.updateStatus(school.id, school.status === 'SUSPENDED' ? 'ACTIVE' : 'SUSPENDED');
      toast.success(school.status === 'SUSPENDED' ? t('schools.reactivated', '{name} is active again.', { name: school.name }) : t('schools.suspendedDone', '{name} is suspended.', { name: school.name }));
      table.reload();
    } catch (error) {
      toast.error(t('schools.statusFailed', 'Could not change the status.'), error.message);
    }
  };

  const columns = [
    {
      key: 'name',
      header: t('school.name', 'School name'),
      sortable: true,
      render: (row) => (
        <div className="min-w-0">
          <p className="truncate font-medium text-slate-900">{row.name}</p>
          <p className="truncate text-xs text-slate-500" dir="ltr">
            {row.slug}
          </p>
        </div>
      ),
    },
    { key: 'city', header: t('school.city', 'City'), render: (row) => [row.city, row.country].filter(Boolean).join(', ') || '—' },
    { key: 'status', header: t('common.status', 'Status'), sortable: true, render: (row) => <SchoolStatusBadge status={row.status} /> },
    {
      key: 'plan',
      header: t('school.plan', 'Plan'),
      render: (row) => (
        <div className="space-y-1">
          <p className="font-medium text-slate-800">{row.bandCode ?? '—'}</p>
          <SubscriptionBadge status={row.subscriptionStatus} />
        </div>
      ),
    },
    { key: 'students', header: t('school.studentsEnrolled', 'Enrolled students'), render: (row) => <UsedOfAllowed used={row.studentsUsed} allowed={row.studentsAllowed} /> },
    { key: 'teachers', header: t('school.teachers', 'Teachers'), render: (row) => <UsedOfAllowed used={row.teachersUsed} allowed={row.teachersAllowed} /> },
    { key: 'createdAt', header: t('common.created', 'Created'), sortable: true, render: (row) => formatDate(row.createdAt) },
  ];

  const filters = (
    <>
      <Select
        aria-label={t('common.status', 'Status')}
        value={status}
        onChange={(event) => setStatus(event.target.value)}
        placeholder={t('schools.allStatuses', 'All statuses')}
        options={['TRIAL', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'ARCHIVED'].map((value) => ({
          value,
          label: { TRIAL: t('school.status.trial', 'Trial'), ACTIVE: t('school.status.active', 'Active'), PAST_DUE: t('school.status.pastDue', 'Past due'), SUSPENDED: t('school.status.suspended', 'Suspended'), ARCHIVED: t('school.status.archived', 'Archived') }[value],
        }))}
        wrapperClassName="w-44"
      />
      <Select
        aria-label={t('school.plan', 'Plan')}
        value={band}
        onChange={(event) => setBand(event.target.value)}
        placeholder={t('schools.allPlans', 'All plans')}
        options={[...new Set(bands.map((entry) => entry.code))].map((code) => ({ value: code, label: code }))}
        wrapperClassName="w-40"
      />
      <Select
        aria-label={t('schools.directory', 'Directory')}
        value={listed}
        onChange={(event) => setListed(event.target.value)}
        placeholder={t('schools.anyListing', 'Listed or not')}
        options={[
          { value: 'true', label: t('schools.listedOnly', 'Listed in the directory') },
          { value: 'false', label: t('schools.notListed', 'Not listed') },
        ]}
        wrapperClassName="w-52"
      />
    </>
  );

  const addButton = (
    <Button variant="cta" icon={Plus} onClick={() => setCreating(true)}>
      {t('schools.add', 'Add school')}
    </Button>
  );

  return (
    <>
      <PageHeader
        title={t('schools.title', 'Schools')}
        description={t('schools.pageHint', 'Create and manage the schools on the platform. Suspending a school blocks all of its users.')}
        actions={addButton}
      />

      {table.error ? (
        <ErrorState error={table.error} onRetry={table.reload} />
      ) : table.data === null ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 6 }, (_, index) => (
            <Skeleton key={index} className="h-14 w-full" />
          ))}
        </div>
      ) : (
        <DataTable
          caption={t('schools.title', 'Schools')}
          columns={columns}
          data={table.rows}
          server={table.server}
          searchPlaceholder={t('schools.searchAdmin', 'Search by name, slug or city…')}
          filters={filters}
          onRowClick={(row) => navigate(`/app/schools/${row.id}`)}
          emptyIcon={Building2}
          emptyTitle={t('schools.empty', 'No schools yet')}
          emptyDescription={t('schools.emptyHint', 'Add the first school to get started.')}
          emptyAction={addButton}
          rowActions={(row) => [
            { label: t('common.view', 'View'), icon: Eye, onClick: () => navigate(`/app/schools/${row.id}`) },
            row.status === 'ACTIVE' || row.status === 'TRIAL' || row.status === 'PAST_DUE'
              ? { label: t('schools.suspend', 'Suspend'), icon: Ban, tone: 'danger', onClick: () => setToggling(row) }
              : row.status === 'SUSPENDED'
                ? { label: t('schools.reactivate', 'Reactivate'), icon: RotateCcw, onClick: () => setToggling(row) }
                : null,
          ]}
        />
      )}

      <CreateSchoolModal
        open={creating}
        onClose={() => setCreating(false)}
        onCreated={(school) => {
          setCreating(false);
          toast.success(t('schools.created', '{name} was created.', { name: school.name }));
          navigate(`/app/schools/${school.id}`);
        }}
      />
      <ConfirmDialog
        open={Boolean(toggling)}
        onClose={() => setToggling(null)}
        onConfirm={confirmToggle}
        tone={suspended ? 'primary' : 'danger'}
        title={suspended ? t('schools.reactivateTitle', 'Reactivate this school?') : t('schools.suspendTitle', 'Suspend this school?')}
        message={
          suspended
            ? t('schools.reactivateMessage', 'Everyone at {name} can sign in again.', { name: toggling?.name })
            : t('schools.suspendMessage', 'Nobody at {name} will be able to sign in until it is reactivated. Their data is not touched.', { name: toggling?.name })
        }
        confirmLabel={suspended ? t('schools.reactivate', 'Reactivate') : t('schools.suspend', 'Suspend')}
      />
    </>
  );
}
