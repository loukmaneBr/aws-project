import { useState } from 'react';
import { ChevronLeft, ChevronRight, ScrollText } from 'lucide-react';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Input } from '@/components/ui/Input';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { apiRoleLabels } from '@/utils/labels';

const PAGE_SIZE = 15;

/** One line of an audit trail: what was done, when, to which record and by whom (role and number — the audit keeps no names), with the reason when given. `source` tags the line when several trails are mixed. */
export function AuditEntry({ entry, source }) {
  const { t, formatDate } = useI18n();
  const roles = apiRoleLabels(t);
  const when = (iso) => `${formatDate(iso, { day: 'numeric', month: 'short', year: 'numeric' })} ${formatDate(iso, { hour: '2-digit', minute: '2-digit' })}`;
  return (
    <li className="py-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm font-medium text-slate-900">{entry.summary}</p>
        <span className="text-xs text-slate-500" dir="ltr">{when(entry.at)}</span>
      </div>
      <p className="mt-1 flex flex-wrap items-center gap-2 text-xs text-slate-500">
        {source && <Badge tone="info">{source}</Badge>}
        <Badge tone="neutral">{entry.action}</Badge>
        <span dir="ltr">{entry.entityType} #{entry.entityId}</span>
        <span>
          {entry.actorUserId == null
            ? t('audit.byPlatform', 'The platform')
            : `${roles[entry.actorRole] ?? entry.actorRole} #${entry.actorUserId}`}
        </span>
      </p>
      {entry.reason && <p className="mt-1 text-xs text-slate-600">{t('audit.reason', 'Reason: {reason}', { reason: entry.reason })}</p>}
    </li>
  );
}

/**
 * An audit trail, newest first: when, who (role and id — the audit stores no names), what was done and to which record,
 * with the reason when one was given. Every service exposes the same shape (`{ items, total, page, size }`), so this takes
 * the service's own loader. The kind-of-record filter is exact (e.g. `Charge`); the record number narrows it to one record (`entityId`, a number or an id such as a UUID).
 */
export function AuditTrail({ load, title, description, filterPlaceholder = 'User' }) {
  const { t } = useI18n();
  const [page, setPage] = useState(0);
  const [entity, setEntity] = useState('');
  const [entityId, setEntityId] = useState('');
  const trail = useAsync((signal) => load({ entity: entity.trim(), entityId: entityId.trim(), page, size: PAGE_SIZE }, { signal }), [page, entity.trim(), entityId.trim()]);
  const pages = trail.data ? Math.max(1, Math.ceil(trail.data.total / trail.data.size)) : 1;

  return (
    <Card>
      <CardHeader title={title} description={description} />
      <div className="mb-4 grid max-w-xl gap-4 sm:grid-cols-2">
        <Input
          label={t('audit.filter', 'Kind of record')}
          placeholder={filterPlaceholder}
          value={entity}
          onChange={(event) => {
            setEntity(event.target.value);
            setPage(0);
          }}
          dir="ltr"
        />
        <Input
          label={t('audit.recordId', 'Record number')}
          value={entityId}
          onChange={(event) => {
            setEntityId(event.target.value);
            setPage(0);
          }}
          dir="ltr"
        />
      </div>
      <AsyncView state={trail} rows={4}>
        {(data) =>
          data.items.length === 0 ? (
            <EmptyState icon={ScrollText} title={t('audit.nothingRecorded', 'Nothing recorded yet')} />
          ) : (
            <>
              <ul className="divide-y divide-slate-100">
                {data.items.map((entry) => (
                  <AuditEntry key={entry.id} entry={entry} />
                ))}
              </ul>
              <div className="mt-4 flex items-center justify-between gap-3">
                <p className="text-xs text-slate-500">{t('audit.page', 'Page {page} of {pages}', { page: page + 1, pages })}</p>
                <div className="flex gap-2">
                  <Button size="sm" variant="outline" icon={ChevronLeft} disabled={page === 0} onClick={() => setPage((p) => p - 1)} aria-label={t('common.previous', 'Previous')} />
                  <Button size="sm" variant="outline" icon={ChevronRight} disabled={page + 1 >= pages} onClick={() => setPage((p) => p + 1)} aria-label={t('common.next', 'Next')} />
                </div>
              </div>
            </>
          )
        }
      </AsyncView>
    </Card>
  );
}
