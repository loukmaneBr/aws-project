import { ScrollText } from 'lucide-react';
import { Link } from 'react-router-dom';
import { auditActionLabel, auditSummaryText } from '@/components/superadmin/platformUi';
import { DataTable } from '@/components/ui/DataTable';
import { ErrorState } from '@/components/ui/ErrorState';
import { Skeleton } from '@/components/ui/Skeleton';
import { useI18n } from '@/hooks/useI18n';

/**
 * The platform audit trail as a table — shared by the global audit page and a school's Activity tab. It takes a
 * `useServerTable` result, so search and paging are the server's; the search box filters by action.
 */
export function AuditTable({ table, icon = ScrollText, showSchool = true, filters, toolbar }) {
  const { t, formatDateTime } = useI18n();

  const columns = [
    { key: 'occurredAt', header: t('audit.when', 'When'), render: (row) => <span className="whitespace-nowrap">{formatDateTime(row.occurredAt)}</span> },
    { key: 'actor', header: t('audit.actor', 'Who'), render: (row) => <span dir="ltr">{row.actor}</span> },
    {
      key: 'action',
      header: t('audit.action', 'Action'),
      render: (row) => {
        const label = auditActionLabel(row.action, t);
        return (
          <div className="min-w-0">
            <p className="font-medium text-slate-900">{label ?? row.action}</p>
            {label && (
              <p dir="ltr" className="max-w-xs truncate font-mono text-[11px] text-slate-500" title={row.action}>
                {row.action}
              </p>
            )}
          </div>
        );
      },
    },
    showSchool && {
      key: 'school',
      header: t('audit.school', 'School'),
      render: (row) => {
        if (!row.organizationSlug && !row.organizationId) return '—';
        const name = row.organizationSlug ?? `#${row.organizationId}`;
        // A purged school has no page any more: its slug (kept in the entry) is shown as plain text, not a dead link.
        return row.organizationId && row.action?.endsWith('/purge') === false ? (
          <Link to={`/app/schools/${row.organizationId}`} className="text-primary-700 underline-offset-2 hover:underline" dir="ltr">
            {name}
          </Link>
        ) : (
          <span dir="ltr">{name}</span>
        );
      },
    },
    { key: 'summary', header: t('audit.summary', 'What happened'), render: (row) => auditSummaryText(row.summary, t) },
  ].filter(Boolean);

  if (table.error) return <ErrorState error={table.error} onRetry={table.reload} />;
  if (table.data === null) {
    return (
      <div className="space-y-3" aria-busy="true">
        {Array.from({ length: 5 }, (_, index) => (
          <Skeleton key={index} className="h-12 w-full" />
        ))}
      </div>
    );
  }
  return (
    <DataTable
      caption={t('audit.title', 'Audit log')}
      columns={columns}
      data={table.rows}
      server={table.server}
      searchPlaceholder={t('audit.search', 'Filter by action…')}
      filters={filters}
      toolbar={toolbar}
      emptyIcon={icon}
      emptyTitle={t('audit.empty', 'No activity recorded')}
      emptyDescription={t('audit.emptyHint', 'Every change the platform makes to a school appears here.')}
    />
  );
}
