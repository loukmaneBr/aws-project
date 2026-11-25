import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Input, Select, Textarea } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { changeRequestApi } from '@/api/changeRequestApi';

/**
 * A teacher asks the school to cancel or move one of their own planned sessions. The request waits in the reviewers' queue
 * (Change requests) until someone with DECIDE_CHANGE_REQUESTS approves or rejects it; nothing changes on the timetable
 * until then. Asking for a substitute is not offered: it needs the name of a colleague, and a teacher cannot list teachers.
 */
export function RequestChangeModal({ open, session, courseName, onClose, onSent }) {
  const { t, formatDate } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const required = t('form.required', 'This field is required');
  const form = useForm({ type: 'CANCEL', proposedStartTime: '', note: '' }, (v) => ({
    proposedStartTime: v.type === 'RESCHEDULE' && !v.proposedStartTime ? required : '',
  }));
  const close = () => !busy && onClose();
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      await changeRequestApi.create(session.id, {
        type: v.type,
        proposedStartTime: v.type === 'RESCHEDULE' ? v.proposedStartTime : undefined,
        note: v.note.trim() || undefined,
      });
      onSent();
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
      title={t('timetable.requestChange', 'Request a change')}
      description={
        session
          ? t('timetable.requestChangeHint', '{course}, {when}. The school decides; nothing changes until a reviewer approves it.', {
              course: courseName,
              when: formatDate(session.startTime, { weekday: 'long', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }),
            })
          : undefined
      }
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="request-change-form" loading={busy}>
            {t('timetable.sendRequest', 'Send request')}
          </Button>
        </>
      }
    >
      <form id="request-change-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Select
          label={t('timetable.changeType', 'What do you need?')}
          {...form.bind('type')}
          options={[
            { value: 'CANCEL', label: t('timetable.changeCancel', 'Cancel this session') },
            { value: 'RESCHEDULE', label: t('timetable.changeReschedule', 'Move it to another time') },
          ]}
        />
        {form.values.type === 'RESCHEDULE' && (
          <Input label={t('timetable.proposedTime', 'Proposed new start')} type="datetime-local" required {...form.bind('proposedStartTime')} error={form.errors.proposedStartTime} />
        )}
        <Textarea label={t('timetable.changeNote', 'Note for the school (optional)')} rows={3} {...form.bind('note')} />
      </form>
    </Modal>
  );
}
