import { useState } from 'react';
import { Ban, FileUp, Pencil, RotateCcw, UserPlus, Users } from 'lucide-react';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { userAdminApi } from '@/api/userAdminApi';
import { ImportModal } from '@/components/people/ImportModal';
import { UserFormModal } from '@/components/people/UserFormModal';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { DataTable } from '@/components/ui/DataTable';
import { ErrorState } from '@/components/ui/ErrorState';
import { Select } from '@/components/ui/Input';
import { ConfirmDialog } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { PersonCell } from '@/components/ui/PersonCell';
import { Skeleton } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useServerTable } from '@/hooks/useServerTable';
import { useToast } from '@/hooks/useToast';
import { apiRoleLabels } from '@/utils/labels';
import { upgradeMessage } from '@/utils/upgrade';
import { isOwner } from '@/utils/permissions';

const PAGE_SIZE = 15;
const ROLE_TABS = ['', 'OWNER', 'ORG_ADMIN', 'BRANCH_MANAGER', 'STAFF', 'TEACHER', 'PARENT', 'STUDENT'];
/** Branch managers and front desk work with families only: the server lists nothing else for them. */
const FAMILY_TABS = ['STUDENT', 'PARENT'];
const ROLE_TONE = { OWNER: 'primary', ORG_ADMIN: 'primary', BRANCH_MANAGER: 'secondary', STAFF: 'secondary', TEACHER: 'accent-1', PARENT: 'accent-2', STUDENT: 'accent-3' };

/**
 * The school's people — owners, administrators, branch managers, front desk, teachers, parents and students — searched,
 * filtered, sorted and paged by the server. An owner or an administrator sees everyone, and only an owner may touch an
 * owner's or an administrator's account. A branch manager or front-desk member works with families only: the Students
 * and Parents tabs, where they can add, edit, deactivate and reactivate (no import — that stays with owners and
 * administrators). Their list is the same school-wide search by role (`GET /api/users?role=STUDENT` or `PARENT`) as everyone's, branch-limited or
 * not: the backend has no branch-scoped student list, and the app never filters students by branch itself. The server enforces every one of
 * these rules; the row actions just do not offer what it would refuse.
 *
 * `initialRole` seeds the role tab — used by the `/app/teachers` route, which is this same page pre-filtered rather
 * than the separate mock page it used to be. It only sets the starting tab; the person can still switch to any
 * other tab from there, same as reaching this page via `/app/users`.
 */
export default function UsersPage({ initialRole = '' }) {
  const { t } = useI18n();
  const toast = useToast();
  const { user: me } = useAuth();
  const owner = isOwner(me);
  const isAdmin = owner || me.apiRole === 'ORG_ADMIN';
  const roles = apiRoleLabels(t);

  const [role, setRole] = useState(isAdmin ? initialRole : FAMILY_TABS.includes(initialRole) ? initialRole : FAMILY_TABS[0]);
  const [status, setStatus] = useState('');
  const [campus, setCampus] = useState('');
  const [editing, setEditing] = useState(null); // null | 'new' | a person row
  const [importing, setImporting] = useState(false);
  const [toggling, setToggling] = useState(null); // the person being deactivated / reactivated
  const campuses = useAsync((signal) => tenantOrganizationApi.branches({ signal }), []);

  const table = useServerTable((query, signal) => userAdminApi.search(query, { signal }), {
    pageSize: PAGE_SIZE,
    initialSort: { key: 'name', dir: 'asc' },
    filters: { role, status, branchId: campus },
  });

  const reloadAll = () => table.reload();

  const mayManage = (row) => (isAdmin ? owner || (row.role !== 'OWNER' && row.role !== 'ORG_ADMIN') : FAMILY_TABS.includes(row.role));
  const reactivating = toggling?.status === 'INACTIVE';

  const confirmToggle = async () => {
    const person = toggling;
    setToggling(null);
    try {
      if (person.status === 'INACTIVE') await userAdminApi.reactivate(person.id);
      else await userAdminApi.deactivate(person.id);
      toast.success(
        person.status === 'INACTIVE'
          ? t('users.reactivated', '{name} can sign in again.', { name: person.name })
          : t('users.deactivated', '{name} can no longer sign in.', { name: person.name }),
      );
      reloadAll();
    } catch (error) {
      toast.error(t('users.statusFailed', 'Could not change this account.'), upgradeMessage(t, error) ?? error.message);
    }
  };

  const columns = [
    {
      key: 'name',
      header: t('users.person', 'Person'),
      sortable: true,
      render: (row) => (
        <PersonCell
          name={row.name}
          subtitle={
            row.email ? (
              <span dir="ltr">{row.email}</span>
            ) : (
              t('users.noLogin', 'No login — reached through a parent')
            )
          }
        />
      ),
    },
    { key: 'role', header: t('users.role', 'Role'), sortable: true, render: (row) => <Badge tone={ROLE_TONE[row.role] ?? 'neutral'}>{roles[row.role] ?? row.role}</Badge> },
    { key: 'phone', header: t('common.phone', 'Phone'), render: (row) => (row.phone ? <span dir="ltr">{row.phone}</span> : '—') },
    {
      key: 'status',
      header: t('common.status', 'Status'),
      sortable: true,
      render: (row) =>
        row.status === 'ACTIVE' ? (
          <Badge tone="success" dot>
            {t('status.active', 'Active')}
          </Badge>
        ) : (
          <Badge tone="neutral" dot>
            {t('status.inactive', 'Inactive')}
          </Badge>
        ),
    },
  ];

  const tabs = (isAdmin ? ROLE_TABS : FAMILY_TABS).map((value) => ({ id: value || 'all', label: value ? roles[value] : t('users.all', 'Everyone') }));

  const filters = (
    <>
      <Select
        aria-label={t('common.status', 'Status')}
        value={status}
        onChange={(event) => setStatus(event.target.value)}
        placeholder={t('users.anyStatus', 'Active and inactive')}
        options={[
          { value: 'ACTIVE', label: t('status.active', 'Active') },
          { value: 'INACTIVE', label: t('status.inactive', 'Inactive') },
        ]}
        wrapperClassName="w-48"
      />
      {isAdmin && (campuses.data ?? []).length > 0 && (
        <Select
          aria-label={t('users.branch', 'Branch')}
          value={campus}
          onChange={(event) => setCampus(event.target.value)}
          placeholder={t('users.anyBranch', 'Any branch')}
          options={(campuses.data ?? []).map((entry) => ({ value: String(entry.id), label: entry.name }))}
          wrapperClassName="w-48"
        />
      )}
    </>
  );

  const actions = (
    <>
      {isAdmin && (
        <Button variant="outline" icon={FileUp} onClick={() => setImporting(true)}>
          {t('users.import', 'Import')}
        </Button>
      )}
      <Button variant="cta" icon={UserPlus} onClick={() => setEditing('new')}>
        {t('users.add', 'New person')}
      </Button>
    </>
  );

  return (
    <>
      <PageHeader
        title={isAdmin ? t('nav.users', 'Users') : t('nav.studentsParents', 'Students and parents')}
        description={
          isAdmin
            ? t('users.pageHint', 'Everyone at your school with an account or a record: create, edit, deactivate and import them.')
            : t('users.pageHintFamily', 'The students and parents of your school: add, edit and deactivate them.')
        }
        actions={actions}
      />

      <>
          <Tabs
            tabs={tabs}
            value={role || 'all'}
            onChange={(id) => setRole(id === 'all' ? '' : id)}
            variant="pills"
            label={t('users.filterRole', 'Filter by role')}
            className="mb-4"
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
              caption={t('users.title', 'People')}
              columns={columns}
              data={table.rows}
              server={table.server}
              searchPlaceholder={t('users.search', 'Search by name or email…')}
              filters={filters}
              onRowClick={(row) => mayManage(row) && setEditing(row)}
              emptyIcon={Users}
              emptyTitle={t('users.empty', 'Nobody matches')}
              emptyDescription={t('users.emptyHint', 'Try a different search or clear the filters — or add the first person.')}
              emptyAction={
                <Button variant="cta" icon={UserPlus} onClick={() => setEditing('new')}>
                  {t('users.add', 'New person')}
                </Button>
              }
              rowActions={(row) =>
                mayManage(row)
                  ? [
                      { label: t('common.edit', 'Edit'), icon: Pencil, onClick: () => setEditing(row) },
                      row.status === 'ACTIVE'
                        ? { label: t('users.deactivate', 'Deactivate'), icon: Ban, tone: 'danger', onClick: () => setToggling(row) }
                        : { label: t('users.reactivate', 'Reactivate'), icon: RotateCcw, onClick: () => setToggling(row) },
                    ]
                  : []
              }
            />
          )}
      </>

      <UserFormModal
        open={Boolean(editing)}
        person={editing === 'new' ? null : editing}
        campuses={campuses.data ?? []}
        onClose={() => setEditing(null)}
        onSaved={(saved, created, courseCount) => {
          setEditing(null);
          toast.success(
            created
              ? courseCount
                ? t('users.createdEnrolled', '{name} was added and enrolled in {count} course(s).', { name: saved.name, count: courseCount })
                : t('users.created', '{name} was added.', { name: saved.name })
              : t('users.saved', '{name} was updated.', { name: saved.name }),
          );
          reloadAll();
        }}
      />
      {isAdmin && (
        <ImportModal
          open={importing}
          onClose={() => setImporting(false)}
          onImported={() => {
            reloadAll();
          }}
        />
      )}
      <ConfirmDialog
        open={Boolean(toggling)}
        onClose={() => setToggling(null)}
        onConfirm={confirmToggle}
        tone={reactivating ? 'primary' : 'danger'}
        title={reactivating ? t('users.reactivateTitle', 'Reactivate this account?') : t('users.deactivateTitle', 'Deactivate this account?')}
        message={
          reactivating
            ? t('users.reactivateMessage', '{name} will be able to sign in again.', { name: toggling?.name })
            : t('users.deactivateMessage', '{name} is signed out at once and cannot sign in until you reactivate the account. Nothing is deleted.', { name: toggling?.name })
        }
        confirmLabel={reactivating ? t('users.reactivate', 'Reactivate') : t('users.deactivate', 'Deactivate')}
      />
    </>
  );
}
