import { useState } from 'react';
import { notificationApi } from '@/api/notificationApi';
import { userAdminApi } from '@/api/userAdminApi';
import { PeoplePicker } from '@/components/notifications/PeoplePicker';
import { Button } from '@/components/ui/Button';
import { CheckboxGroup, Input, Select, Textarea } from '@/components/ui/Input';
import { ConfirmDialog } from '@/components/ui/Modal';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { apiRoleLabels } from '@/utils/labels';

const ROLES = ['OWNER', 'ORG_ADMIN', 'BRANCH_MANAGER', 'STAFF', 'TEACHER', 'PARENT', 'STUDENT'];

/** An administrator may search every role by name; the picker is told how. */
const searchEveryone = async (q, signal) => (await userAdminApi.search({ q, status: 'ACTIVE', size: 8 }, { signal })).content;

/**
 * Sends a NOTICE into people's notification inboxes (`POST /api/notifications/broadcast`, owners and administrators only; the
 * server refuses everyone else): to everyone, to some groups, or to named people, with a type (information, warning or
 * alert). It is one-way — the person reads it in Notifications — and the server keeps no list of what was sent. A notice to a
 * whole group asks for confirmation first because it cannot be recalled.
 */
export function NoticeComposer({ onSent }) {
  const { t } = useI18n();
  const roleLabels = apiRoleLabels(t);
  const [people, setPeople] = useState([]);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [confirming, setConfirming] = useState(null);
  const required = t('form.required', 'This field is required');

  const form = useForm({ audience: 'all', roles: [], type: 'INFO', title: '', message: '' }, (v) => ({
    roles: v.audience === 'roles' && v.roles.length === 0 ? t('notices.chooseRoles', 'Choose at least one group.') : '',
    people: v.audience === 'people' && people.length === 0 ? t('notices.choosePeople', 'Choose at least one person.') : '',
    title: v.title.trim() ? '' : required,
    message: v.message.trim() ? '' : required,
  }));

  const send = async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      const body = {
        type: v.type,
        title: v.title.trim(),
        message: v.message.trim(),
        ...(v.audience === 'all' ? { all: true } : v.audience === 'roles' ? { roles: v.roles } : { userIds: people.map((person) => person.id) }),
      };
      const result = await notificationApi.broadcast(body);
      form.reset({ audience: v.audience, roles: [], type: 'INFO', title: '', message: '' });
      setPeople([]);
      onSent?.(result?.recipients ?? 0);
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  };

  const submit = form.handleSubmit(async (v) => {
    if (v.audience === 'people' && people.length === 0) return;
    // A notice to a whole group cannot be recalled: say so before it goes.
    if (v.audience !== 'people') setConfirming(v);
    else await send(v);
  });

  return (
    <>
      <form onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Select
          label={t('notices.audience', 'Who gets it')}
          {...form.bind('audience')}
          options={[
            { value: 'all', label: t('notices.everyone', 'Everyone in the school') },
            { value: 'roles', label: t('notices.someGroups', 'Some groups') },
            { value: 'people', label: t('notices.namedPeople', 'Specific people') },
          ]}
        />
        {form.values.audience === 'roles' && (
          <CheckboxGroup
            label={t('notices.groups', 'Groups')}
            options={ROLES.map((role) => ({ value: role, label: roleLabels[role] }))}
            value={form.values.roles}
            onChange={(value) => form.setValue('roles', value)}
            error={form.errors.roles}
          />
        )}
        {form.values.audience === 'people' && <PeoplePicker value={people} onChange={setPeople} search={searchEveryone} error={people.length === 0 ? form.errors.people : ''} />}
        <Select
          label={t('notices.type', 'Kind of notice')}
          {...form.bind('type')}
          options={[
            { value: 'INFO', label: t('notices.typeInfo', 'Information') },
            { value: 'WARNING', label: t('notices.typeWarning', 'Warning') },
            { value: 'ALERT', label: t('notices.typeAlert', 'Alert') },
          ]}
        />
        <Input label={t('notices.title', 'Title')} required maxLength={120} {...form.bind('title')} error={form.errors.title} />
        <Textarea label={t('notices.message', 'Message')} required rows={5} maxLength={2000} {...form.bind('message')} error={form.errors.message} />
        <div className="flex flex-wrap items-center justify-between gap-3">
          <p className="max-w-md text-xs text-slate-500">{t('notices.noticeHint', 'It arrives in everyone’s Notifications and cannot be recalled once sent.')}</p>
          <Button type="submit" loading={busy}>
            {t('notices.sendNotice', 'Send notice')}
          </Button>
        </div>
      </form>
      <ConfirmDialog
        open={Boolean(confirming)}
        onClose={() => setConfirming(null)}
        tone="primary"
        title={t('notices.confirmTitle', 'Send this notice?')}
        message={
          confirming?.audience === 'all'
            ? t('notices.confirmAll', 'Everyone in the school will get it in their Notifications. It cannot be recalled.')
            : t('notices.confirmRoles', 'Everyone in the chosen groups will get it in their Notifications. It cannot be recalled.')
        }
        confirmLabel={t('notices.sendNotice', 'Send notice')}
        onConfirm={() => {
          const target = confirming;
          setConfirming(null);
          send(target);
        }}
      />
    </>
  );
}
