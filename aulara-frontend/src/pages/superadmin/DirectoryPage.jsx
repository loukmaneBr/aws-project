import { useState } from 'react';
import { EyeOff, Globe, ShieldCheck, Star } from 'lucide-react';
import { Link } from 'react-router-dom';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { SchoolStatusBadge } from '@/components/superadmin/platformUi';
import { Badge } from '@/components/ui/Badge';
import { DataTable } from '@/components/ui/DataTable';
import { ErrorState } from '@/components/ui/ErrorState';
import { Select } from '@/components/ui/Input';
import { PageHeader } from '@/components/ui/PageHeader';
import { ReasonDialog } from '@/components/ui/ReasonDialog';
import { Skeleton } from '@/components/ui/Skeleton';
import { useI18n } from '@/hooks/useI18n';
import { useServerTable } from '@/hooks/useServerTable';
import { useToast } from '@/hooks/useToast';

/**
 * Super Admin: which schools the public directory shows (PA-20). The owner opts in; the platform can hide a school
 * (a reason is required; the owner's own choice is not touched) or feature it so it is listed first.
 */
export default function DirectoryPage() {
  const { t } = useI18n();
  const toast = useToast();
  const [view, setView] = useState('listed'); // listed | hidden | private | all
  const [blocking, setBlocking] = useState(null);

  const filters = { listed: view === 'listed' ? true : view === 'private' ? false : undefined, blocked: view === 'hidden' ? true : undefined };
  const table = useServerTable((query, signal) => platformConsoleApi.search(query, { signal }), { pageSize: 10, initialSort: { key: 'name', dir: 'asc' }, filters });

  const change = async (school, next, message) => {
    try {
      await platformConsoleApi.directory(school.id, next);
      toast.success(message);
      table.reload();
    } catch (error) {
      toast.error(t('directory.failed', 'That change was refused.'), error.message);
    }
  };

  const columns = [
    {
      key: 'name',
      header: t('school.name', 'School name'),
      sortable: true,
      render: (row) => (
        <div className="min-w-0">
          <Link to={`/app/schools/${row.id}`} className="truncate font-medium text-slate-900 hover:text-primary-700 hover:underline" onClick={(event) => event.stopPropagation()}>
            {row.name}
          </Link>
          <p className="truncate text-xs text-slate-500" dir="ltr">{row.slug}</p>
        </div>
      ),
    },
    { key: 'city', header: t('school.city', 'City'), render: (row) => [row.city, row.country].filter(Boolean).join(', ') || '—' },
    { key: 'status', header: t('common.status', 'Status'), sortable: true, render: (row) => <SchoolStatusBadge status={row.status} /> },
    { key: 'owner', header: t('directory.ownerChoice', 'Owner’s choice'), render: (row) => <Badge tone={row.publicListed ? 'success' : 'neutral'} dot>{row.publicListed ? t('school.directory.listed', 'Listed') : t('school.directory.private', 'Private')}</Badge> },
    {
      key: 'platform',
      header: t('directory.platform', 'Platform'),
      render: (row) =>
        row.directoryBlocked ? (
          <Badge tone="danger" icon={EyeOff}>{t('school.directory.blocked', 'Hidden by the platform')}</Badge>
        ) : row.directoryFeatured ? (
          <Badge tone="accent-1" icon={Star}>{t('directory.featuredBadge', 'Featured')}</Badge>
        ) : (
          <span className="text-slate-400">—</span>
        ),
    },
  ];

  const filterBar = (
    <Select
      aria-label={t('directory.view', 'Show')}
      value={view}
      onChange={(event) => setView(event.target.value)}
      options={[
        { value: 'listed', label: t('directory.view.listed', 'Listed by their owners') },
        { value: 'hidden', label: t('directory.view.hidden', 'Hidden by the platform') },
        { value: 'private', label: t('directory.view.private', 'Private') },
        { value: 'all', label: t('directory.view.all', 'All schools') },
      ]}
      wrapperClassName="w-60"
    />
  );

  return (
    <>
      <PageHeader
        title={t('directory.title', 'Public directory')}
        description={t('directory.pageHint', 'Schools appear in the public directory only when their owner opts in. You can still hide or feature a school here.')}
      />
      {table.error ? (
        <ErrorState error={table.error} onRetry={table.reload} />
      ) : table.data === null ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 5 }, (_, index) => <Skeleton key={index} className="h-14 w-full" />)}
        </div>
      ) : (
        <DataTable
          caption={t('directory.title', 'Public directory')}
          columns={columns}
          data={table.rows}
          server={table.server}
          filters={filterBar}
          searchPlaceholder={t('schools.searchAdmin', 'Search by name, slug or city…')}
          emptyIcon={Globe}
          emptyTitle={t('directory.empty', 'No schools match')}
          rowActions={(row) => [
            row.directoryBlocked
              ? { label: t('lifecycle.unblock', 'Allow in directory'), icon: ShieldCheck, onClick: () => change(row, { blocked: false, featured: false }, t('lifecycle.unblocked', 'The school can appear in the directory again.')) }
              : { label: t('lifecycle.block', 'Hide from directory'), icon: EyeOff, tone: 'danger', onClick: () => setBlocking(row) },
            !row.directoryBlocked
              ? row.directoryFeatured
                ? { label: t('directory.unfeature', 'Stop featuring'), icon: Star, onClick: () => change(row, { blocked: false, featured: false }, t('lifecycle.notFeatured', 'No longer featured.')) }
                : { label: t('directory.feature', 'Feature'), icon: Star, onClick: () => change(row, { blocked: false, featured: true }, t('lifecycle.nowFeatured', 'Featured in the directory.')) }
              : null,
          ]}
        />
      )}

      <ReasonDialog
        open={Boolean(blocking)}
        onClose={() => setBlocking(null)}
        title={t('lifecycle.block', 'Hide from directory')}
        message={t('lifecycle.blockMessage', 'The school disappears from the public directory and its public page. The owner’s own choice is not changed.')}
        confirmLabel={t('lifecycle.block', 'Hide from directory')}
        onSubmit={async (reason) => {
          await platformConsoleApi.directory(blocking.id, { blocked: true, reason, featured: false });
          toast.success(t('lifecycle.blocked', 'The school is hidden from the directory.'));
          table.reload();
        }}
      />
    </>
  );
}
