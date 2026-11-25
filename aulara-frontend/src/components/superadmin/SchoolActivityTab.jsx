import { History } from 'lucide-react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { AuditTable } from '@/components/superadmin/AuditTable';
import { useServerTable } from '@/hooks/useServerTable';

/** PA-21: what the platform has done to this one school (the same trail as the global audit page, filtered). */
export function SchoolActivityTab({ organizationId }) {
  const table = useServerTable((query, signal) => platformConsoleApi.audit({ organizationId, action: query.q, page: query.page, size: query.size }, { signal }), { pageSize: 10 });
  return <AuditTable table={table} icon={History} showSchool={false} />;
}
