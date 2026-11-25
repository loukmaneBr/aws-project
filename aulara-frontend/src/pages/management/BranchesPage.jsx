import { useState } from 'react';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { Building2, Pencil, Plus } from 'lucide-react';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Input, Switch, Textarea } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { useAsync } from '@/hooks/useAsync';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';
import { useToast } from '@/hooks/useToast';

function BranchForm({ branch, onClose, onSaved }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const editing = Boolean(branch);

  const form = useForm({ name: branch?.name ?? '', address: branch?.address ?? '', active: branch?.active ?? true }, (v) => ({
    name: v.name.trim() ? '' : t('form.required', 'This field is required'),
  }));

  const save = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      const name = v.name.trim();
      const address = v.address.trim();
      // An edit replaces name, address and `active` together (a blank address clears it); a new branch is open.
      if (editing) await tenantOrganizationApi.updateBranch(branch.id, { name, address: address || null, active: v.active });
      else await tenantOrganizationApi.createBranch({ name, address: address || undefined });
      onSaved(editing);
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });

  const serverError = (field) => failure?.fieldErrors?.find((entry) => entry.field === field)?.message;

  return (
    <form onSubmit={save} noValidate className="space-y-4">
      {failure && !failure.fieldErrors?.length && (
        <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
          {failure.status === 409 ? t('branch.nameTaken', 'Another branch of your school already has this name.') : failure.message}
        </p>
      )}
      <Input label={t('branch.name', 'Name')} required maxLength={255} {...form.bind('name')} error={form.errors.name || serverError('name')} />
      <Textarea label={t('branch.address', 'Address')} rows={3} maxLength={500} {...form.bind('address')} error={serverError('address')} />
      {editing && (
        <div>
          <div className="flex items-center gap-3">
            <Switch checked={form.values.active} onChange={(next) => form.setValue('active', next)} label={t('branch.open', 'Open')} />
            <span className="text-sm font-medium text-slate-700">{form.values.active ? t('branch.open', 'Open') : t('branch.closed', 'Closed')}</span>
          </div>
          <p className="mt-1.5 text-xs text-slate-500">{t('branch.openHint', 'Closing a branch never deletes it: it stays in the list, marked closed, and you can reopen it.')}</p>
        </div>
      )}
      <div className="flex justify-end gap-2">
        <Button type="button" variant="outline" onClick={onClose}>
          {t('common.cancel', 'Cancel')}
        </Button>
        <Button type="submit" loading={busy}>
          {t('common.save', 'Save')}
        </Button>
      </div>
    </form>
  );
}

/**
 * The school's branches (`/api/organization/branches`; the screens used to call them campuses, and this page used to be a tab of Settings). OWNER and ORG_ADMIN can add
 * one, rename it, give it an address and close or reopen it (`POST` / `PUT /api/organization/branches`) — the route admits
 * only them. A branch can never be deleted: closing it is the only removal, and two branches of a school cannot share a name
 * (the server answers 409).
 */
export default function BranchesPage() {
  const { t } = useI18n();
  const toast = useToast();
  const { reloadSchool } = useTenant();
  const branches = useAsync((signal) => tenantOrganizationApi.branches({ signal }), []);
  const [editing, setEditing] = useState(null); // null: closed, 'new', or a branch

  const saved = (wasEdit) => {
    setEditing(null);
    branches.reload();
    reloadSchool(); // the school record (and so the sidebar's branch line) lists the branches too
    toast.success(wasEdit ? t('branch.updated', 'Branch saved.') : t('branch.created', 'Branch added.'));
  };

  return (
    <>
      <PageHeader
        title={t('branch.title', 'Branches')}
        description={t('branch.hint', 'The places your school teaches at. They filter people, courses and fees across the app.')}
        actions={
          <Button icon={Plus} onClick={() => setEditing('new')}>
            {t('branch.add', 'Add branch')}
          </Button>
        }
      />
      <Card padded={false}>
        <AsyncView state={branches} rows={3} rowClassName="h-14 w-full">
          {(list) =>
            list.length === 0 ? (
              <EmptyState icon={Building2} title={t('branch.empty', 'No branch yet')} />
            ) : (
              <ul className="divide-y divide-slate-100">
                {list.map((branch) => (
                  <li key={branch.id} className="flex items-center gap-3 px-5 py-3.5 sm:px-6">
                    <span className="grid h-10 w-10 shrink-0 place-items-center rounded-lg bg-primary-50 text-primary-700 dark:bg-primary-500/10 dark:text-primary-300">
                      <Building2 className="h-5 w-5" aria-hidden="true" />
                    </span>
                    <div className="min-w-0 flex-1">
                      <p className="flex flex-wrap items-center gap-2 text-sm font-semibold text-slate-900">
                        {branch.name}
                        {!branch.active && <Badge tone="neutral">{t('branch.closed', 'Closed')}</Badge>}
                      </p>
                      <p className="truncate text-sm text-slate-500">{branch.address || t('branch.noAddress', 'No address')}</p>
                    </div>
                    <Button size="sm" variant="outline" icon={Pencil} onClick={() => setEditing(branch)}>
                      {t('common.edit', 'Edit')}
                    </Button>
                  </li>
                ))}
              </ul>
            )
          }
        </AsyncView>
      </Card>
      <Modal
        open={Boolean(editing)}
        onClose={() => setEditing(null)}
        title={editing === 'new' ? t('branch.add', 'Add branch') : t('branch.edit', 'Edit branch')}
        size="md"
      >
        <BranchForm branch={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={saved} />
      </Modal>
    </>
  );
}
