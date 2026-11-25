import { useState } from 'react';
import { CalendarOff, DoorClosed, Pencil, Plus, Trash2 } from 'lucide-react';
import { roomApi } from '@/api/roomApi';
import { holidayApi } from '@/api/holidayApi';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { Input, Select } from '@/components/ui/Input';
import { ConfirmDialog, Modal } from '@/components/ui/Modal';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { hasCapability } from '@/utils/permissions';

/**
 * The two calendar set-ups the timetable runs on, shown as tabs of the Schedule page: the school's rooms and its holidays. Both are read by the
 * staff-level roles and changed by whoever holds the capability (MANAGE_ROOMS for rooms, MANAGE_SCHEDULE_TEMPLATES for holidays). Academic years,
 * terms, levels and subjects no longer exist in the backend, so there is nothing for them.
 */

/**
 * Rooms are capability-delegated: owner/administrator always pass, anyone else needs MANAGE_ROOMS granted (the branch-lead
 * preset carries it). The server still confines a branch-scoped holder to their own branch(es).
 */
function useCanManageRooms() {
  const { user } = useAuth();
  return hasCapability(user, 'MANAGE_ROOMS');
}

/**
 * Holidays are capability-delegated, not role-widened: owner/administrator always pass, anyone else
 * (branch manager included) needs the MANAGE_SCHEDULE_TEMPLATES capability explicitly granted —
 * the same model as rooms above.
 */
function useCanManageHolidays() {
  const { user } = useAuth();
  return hasCapability(user, 'MANAGE_SCHEDULE_TEMPLATES');
}

// ------------------------------------------------------------------------------------------------------------ rooms

export function RoomsTab() {
  const { t } = useI18n();
  const toast = useToast();
  const canManage = useCanManageRooms();
  const branches = useAsync((signal) => tenantOrganizationApi.branches({ signal }), []);
  const [branchFilter, setBranchFilter] = useState('');
  const rooms = useAsync((signal) => roomApi.list({ branchId: branchFilter || undefined, signal }), [branchFilter]);
  const [editing, setEditing] = useState(null); // null | 'new' | a room row
  // The dialog opens on the room as the server holds it now (`GET /api/rooms/{id}`), not on the row as it was listed.
  const startEdit = async (room) => {
    try {
      setEditing(await roomApi.get(room.id));
    } catch (failure) {
      toast.error(t('structure.actionFailed', 'That could not be done.'), failure.message);
    }
  };

  const branchOptions = (branches.data ?? []).map((branch) => ({
    value: String(branch.id),
    label: branch.active ? branch.name : t('users.branchInactive', '{name} (closed)', { name: branch.name }),
  }));
  const branchName = (branchId) => branches.data?.find((branch) => branch.id === branchId)?.name ?? branchId;

  return (
    <Card>
      <CardHeader
        title={t('structure.rooms', 'Rooms')}
        description={t('structure.roomsHint', 'The physical rooms available for scheduling sessions.')}
        action={
          canManage && (
            <Button icon={Plus} disabled={!branches.data} onClick={() => setEditing('new')}>
              {t('structure.addRoom', 'Add room')}
            </Button>
          )
        }
      />
      {(branches.data ?? []).length > 1 && (
        <div className="mb-4 max-w-xs">
          <Select
            aria-label={t('structure.branch', 'Branch')}
            value={branchFilter}
            onChange={(e) => setBranchFilter(e.target.value)}
            placeholder={t('common.all', 'All')}
            options={branchOptions}
          />
        </div>
      )}
      <AsyncView state={rooms}>
        {(rows) =>
          rows.length === 0 ? (
            <EmptyState icon={DoorClosed} title={t('structure.noRooms', 'No rooms yet')} description={t('structure.noRoomsHint', 'Add the first room to get started.')} action={canManage && <Button icon={Plus} disabled={!branches.data} onClick={() => setEditing('new')}>{t('structure.addRoom', 'Add room')}</Button>} />
          ) : (
            <ul className="divide-y divide-slate-100">
              {rows.map((room) => (
                <li key={room.id} className="flex items-center justify-between gap-3 py-3">
                  <div className="min-w-0">
                    <p className="truncate font-medium text-slate-900">{room.name}</p>
                    <p className="text-xs text-slate-500">{branchName(room.branchId)}</p>
                    {!room.active && (
                      <Badge tone="neutral" className="mt-1">
                        {t('status.inactive', 'Inactive')}
                      </Badge>
                    )}
                  </div>
                  {canManage && (
                    <div className="flex shrink-0 gap-2">
                      <Button size="sm" variant="ghost" icon={Pencil} onClick={() => startEdit(room)}>
                        {t('common.edit', 'Edit')}
                      </Button>
                    </div>
                  )}
                </li>
              ))}
            </ul>
          )
        }
      </AsyncView>
      {canManage && (
        <RoomFormModal
          key={editing === 'new' ? 'new' : editing?.id}
          open={Boolean(editing)}
          room={editing === 'new' ? null : editing}
          branchOptions={branchOptions}
          defaultBranchId={branchFilter}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); rooms.reload(); toast.success(t('structure.saved', 'Saved.')); }}
        />
      )}
    </Card>
  );
}

function RoomFormModal({ open, room, branchOptions, defaultBranchId, onClose, onSaved }) {
  const { t } = useI18n();
  const editing = Boolean(room);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const validate = (v) => ({
    branchId: !editing && !v.branchId ? t('form.required', 'This field is required') : '',
    name: v.name.trim() ? '' : t('form.required', 'This field is required'),
  });
  const form = useForm(editing ? { name: room.name, active: room.active } : { branchId: defaultBranchId ?? '', name: '' }, validate);
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      if (editing) await roomApi.update(room.id, { name: v.name.trim(), active: v.active });
      else await roomApi.create({ branchId: Number(v.branchId), name: v.name.trim() });
      onSaved();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });
  return (
    <Modal
      open={open}
      onClose={close}
      title={editing ? t('structure.editRoom', 'Edit room') : t('structure.addRoom', 'Add room')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="room-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="room-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        {editing ? (
          <p className="text-sm text-slate-500">{t('structure.branch', 'Branch')}: {branchOptions.find((o) => o.value === String(room.branchId))?.label ?? room.branchId}</p>
        ) : (
          <Select label={t('structure.branch', 'Branch')} required {...form.bind('branchId')} error={form.errors.branchId} placeholder={t('common.select', 'Select…')} options={branchOptions} />
        )}
        <Input label={t('structure.roomName', 'Room name')} required placeholder="A101" {...form.bind('name')} error={form.errors.name} />
        {editing && (
          <label className="flex items-center gap-2.5 text-sm text-slate-700">
            <input type="checkbox" className="h-4 w-4 rounded border-slate-300 accent-primary-500" checked={form.values.active} onChange={(e) => form.setValue('active', e.target.checked)} />
            {t('structure.active', 'Active')}
          </label>
        )}
      </form>
    </Modal>
  );
}

// ------------------------------------------------------------------------------------------------------ holidays

export function HolidaysTab() {
  const { t, formatDate } = useI18n();
  const toast = useToast();
  const canManage = useCanManageHolidays();
  const holidays = useAsync((signal) => holidayApi.list({ signal }), []);
  const [adding, setAdding] = useState(false);
  const [addKey, setAddKey] = useState(0);
  const [deleting, setDeleting] = useState(null);

  const openAdd = () => {
    setAddKey((key) => key + 1);
    setAdding(true);
  };

  const remove = async (holiday) => {
    try {
      await holidayApi.delete(holiday.id);
      toast.success(t('structure.holidayRemoved', '{label} removed.', { label: holiday.label }));
      holidays.reload();
    } catch (failure) {
      toast.error(t('structure.actionFailed', 'That could not be done.'), failure.message);
    }
  };

  return (
    <Card>
      <CardHeader
        title={t('structure.holidays', 'Holidays')}
        description={t('structure.holidaysHint', 'Dates the school is closed — the schedule generator skips them automatically.')}
        action={
          canManage && (
            <Button icon={Plus} onClick={openAdd}>
              {t('structure.addHoliday', 'Add holiday')}
            </Button>
          )
        }
      />
      <AsyncView state={holidays}>
        {(rows) =>
          rows.length === 0 ? (
            <EmptyState icon={CalendarOff} title={t('structure.noHolidays', 'No holidays yet')} description={t('structure.noHolidaysHint', 'Add the first closed date to get started.')} action={canManage && <Button icon={Plus} onClick={openAdd}>{t('structure.addHoliday', 'Add holiday')}</Button>} />
          ) : (
            <ul className="divide-y divide-slate-100">
              {rows.map((holiday) => (
                <li key={holiday.id} className="flex items-center justify-between gap-3 py-3">
                  <div className="min-w-0">
                    <p className="truncate font-medium text-slate-900">{holiday.label}</p>
                    <p className="text-xs text-slate-500">{formatDate(holiday.date)}</p>
                  </div>
                  {canManage && (
                    <Button size="sm" variant="ghost" icon={Trash2} onClick={() => setDeleting(holiday)}>
                      {t('common.remove', 'Remove')}
                    </Button>
                  )}
                </li>
              ))}
            </ul>
          )
        }
      </AsyncView>
      {canManage && (
        <>
          <HolidayFormModal key={addKey} open={adding} onClose={() => setAdding(false)} onSaved={() => { setAdding(false); holidays.reload(); toast.success(t('structure.saved', 'Saved.')); }} />
          <ConfirmDialog
            open={Boolean(deleting)}
            onClose={() => setDeleting(null)}
            tone="danger"
            title={t('structure.removeHolidayTitle', 'Remove {label}?', { label: deleting?.label })}
            message={t('structure.removeHolidayMessage', 'The schedule generator will stop skipping this date.')}
            confirmLabel={t('common.remove', 'Remove')}
            onConfirm={() => { const holiday = deleting; setDeleting(null); remove(holiday); }}
          />
        </>
      )}
    </Card>
  );
}

function HolidayFormModal({ open, onClose, onSaved }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const validate = (v) => ({
    date: v.date ? '' : t('form.required', 'This field is required'),
    label: v.label.trim() ? '' : t('form.required', 'This field is required'),
  });
  const form = useForm({ date: '', label: '' }, validate);
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await holidayApi.create({ date: v.date, label: v.label.trim() });
      onSaved();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });
  return (
    <Modal
      open={open}
      onClose={close}
      title={t('structure.addHoliday', 'Add holiday')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="holiday-form" loading={busy}>
            {t('common.save', 'Save')}
          </Button>
        </>
      }
    >
      <form id="holiday-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Input label={t('structure.holidayDate', 'Date')} type="date" required {...form.bind('date')} error={form.errors.date} />
        <Input label={t('structure.holidayLabel', 'Label')} required placeholder={t('structure.holidayLabelPlaceholder', 'Independence Day')} {...form.bind('label')} error={form.errors.label} />
      </form>
    </Modal>
  );
}
