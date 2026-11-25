import { useState } from 'react';
import { BookOpen, Building2, CalendarClock, Landmark, ScrollText, Users } from 'lucide-react';
import { courseAuditApi } from '@/api/courseAuditApi';
import { financeAuditApi } from '@/api/financeAuditApi';
import { organizationAuditApi } from '@/api/organizationAuditApi';
import { sessionAuditApi } from '@/api/sessionAuditApi';
import { userAuditApi } from '@/api/userAuditApi';
import { AuditEntry, AuditTrail } from '@/components/audit/AuditTrail';
import { AsyncView } from '@/components/ui/AsyncView';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { PageHeader } from '@/components/ui/PageHeader';
import { Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';

const LATEST = 15;

/**
 * The school's audit log, for the owner and the administrators: the five trails the services keep — people, scheduling, finance, courses and
 * the organization itself — in ONE page with a source filter. "All sources" mixes the latest entries of the five, newest first; choosing a
 * source shows that trail in full, with its record filters and paging. (They used to sit as History tabs inside People, Timetable, Fees, the
 * school structure and Settings.)
 */
export default function AuditLogPage() {
  const { t } = useI18n();
  const [source, setSource] = useState('all');
  const sources = [
    { id: 'users', label: t('audit.source.users', 'People'), icon: Users, load: userAuditApi.list, filter: 'User', title: t('users.historyTitle', 'People history'), hint: t('users.historyHint', 'Accounts created, changed, deactivated or reactivated, and imports, with who did it. Names are not kept in the history: people appear by role and number.') },
    { id: 'sessions', label: t('audit.source.sessions', 'Scheduling'), icon: CalendarClock, load: sessionAuditApi.list, filter: 'Attendance', title: t('timetable.historyTitle', 'Scheduling history'), hint: t('timetable.historyHint', 'Teacher substitutions and attendance corrections, with who made them and why.') },
    { id: 'finance', label: t('audit.source.finance', 'Finance'), icon: Landmark, load: financeAuditApi.list, filter: 'Charge', title: t('fees.historyTitle', 'Finance history'), hint: t('fees.historyHint', 'Charges voided and payments put on charges by hand, with who did it and why.') },
    { id: 'courses', label: t('audit.source.courses', 'Courses'), icon: BookOpen, load: courseAuditApi.list, filter: 'Course', title: t('structure.history', 'History'), hint: t('structure.historyHint', 'Who created, changed, archived or placed what in the school structure.') },
    { id: 'organization', label: t('audit.source.organization', 'Organization'), icon: Building2, load: organizationAuditApi.list, filter: 'Organization', title: t('orgAudit.title', 'Activity'), hint: t('orgAudit.hint', 'What has been done to your school itself: status changes, plan and invoice decisions, data exports.') },
  ];
  const chosen = sources.find((entry) => entry.id === source);

  return (
    <>
      <PageHeader title={t('nav.auditLog', 'Audit log')} description={t('audit.logHint', 'Who did what in your school, from the five trails the system keeps. Pick a source to see one of them in full.')} />
      <Tabs
        className="mb-4"
        variant="pills"
        label={t('audit.sourceFilter', 'Source')}
        value={source}
        onChange={setSource}
        tabs={[{ id: 'all', label: t('audit.source.all', 'All sources'), icon: ScrollText }, ...sources.map(({ id, label, icon }) => ({ id, label, icon }))]}
      />
      {chosen ? <AuditTrail key={chosen.id} load={chosen.load} filterPlaceholder={chosen.filter} title={chosen.title} description={chosen.hint} /> : <AllSources sources={sources} />}
    </>
  );
}

/** The newest entries of every trail, mixed and sorted. A trail that cannot be read is named instead of hiding the others. */
function AllSources({ sources }) {
  const { t } = useI18n();
  const state = useAsync(
    async (signal) => {
      const answers = await Promise.allSettled(sources.map((entry) => entry.load({ page: 0, size: LATEST }, { signal })));
      const rows = answers.flatMap((answer, index) => (answer.status === 'fulfilled' ? answer.value.items.map((item) => ({ item, source: sources[index].label })) : []));
      rows.sort((a, b) => new Date(`${b.item.at}`) - new Date(`${a.item.at}`));
      return { rows: rows.slice(0, LATEST * 2), failed: answers.flatMap((answer, index) => (answer.status === 'rejected' ? [sources[index].label] : [])) };
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [],
  );
  return (
    <Card>
      <CardHeader
        title={t('audit.allTitle', 'Latest across all sources')}
        description={t('audit.allHint', 'The newest entries of the five trails, mixed. Pick a source above for its full history, with filters and pages.')}
      />
      <AsyncView state={state} rows={5}>
        {(data) => (
          <>
            {data.failed.length > 0 && <p role="status" className="mb-3 text-sm text-warning-700">{t('audit.someFailed', 'Could not read: {sources}.', { sources: data.failed.join(', ') })}</p>}
            {data.rows.length === 0 ? (
              <EmptyState icon={ScrollText} title={t('audit.nothingRecorded', 'Nothing recorded yet')} />
            ) : (
              <ul className="divide-y divide-slate-100">
                {data.rows.map(({ item, source }) => (
                  <AuditEntry key={`${source}-${item.id}`} entry={item} source={source} />
                ))}
              </ul>
            )}
          </>
        )}
      </AsyncView>
    </Card>
  );
}
