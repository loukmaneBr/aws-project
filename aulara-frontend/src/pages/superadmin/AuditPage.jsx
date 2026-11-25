import { useState } from 'react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { AuditTable } from '@/components/superadmin/AuditTable';
import { Input } from '@/components/ui/Input';
import { PageHeader } from '@/components/ui/PageHeader';
import { useI18n } from '@/hooks/useI18n';
import { useServerTable } from '@/hooks/useServerTable';

/** Super Admin: everything the platform has done to any school, newest first (PA-21). Filter by action, school and date. */
export default function AuditPage() {
  const { t } = useI18n();
  const [organizationId, setOrganizationId] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');

  const table = useServerTable(
    (query, signal) => platformConsoleApi.audit({ organizationId: organizationId || undefined, action: query.q, from: from || undefined, to: to || undefined, page: query.page, size: query.size }, { signal }),
    { pageSize: 15, filters: { organizationId, from, to } },
  );

  const filters = (
    <>
      <Input aria-label={t('audit.schoolId', 'School ID')} placeholder={t('audit.schoolId', 'School ID')} type="number" min="1" dir="ltr" value={organizationId} onChange={(event) => setOrganizationId(event.target.value)} wrapperClassName="w-32" />
      <Input aria-label={t('audit.from', 'From')} type="date" dir="ltr" value={from} onChange={(event) => setFrom(event.target.value)} wrapperClassName="w-44" />
      <Input aria-label={t('audit.to', 'To')} type="date" dir="ltr" value={to} onChange={(event) => setTo(event.target.value)} wrapperClassName="w-44" />
    </>
  );

  return (
    <>
      <PageHeader title={t('audit.title', 'Audit log')} description={t('audit.pageHint', 'Every change the platform makes to a school, with who did it and when. School records themselves are never shown here.')} />
      <AuditTable table={table} filters={filters} />
    </>
  );
}
