import { useEffect, useState } from 'react';
import { Button } from './Button';
import { Textarea } from './Input';
import { Modal } from './Modal';
import { useI18n } from '@/hooks/useI18n';

/**
 * A decision that needs a stated reason (suspend, reject, block, void…). The reason is required by the backend, so the
 * form asks for it up front; a rejected request keeps the dialog open and shows the server's message.
 * `onSubmit(reason)` may be async — the dialog closes when it resolves and shows the error if it throws.
 */
export function ReasonDialog({ open, onClose, onSubmit, title, message, label, confirmLabel, tone = 'danger', required = true }) {
  const { t } = useI18n();
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (open) {
      setReason('');
      setError('');
      setBusy(false);
    }
  }, [open]);

  const submit = async (event) => {
    event?.preventDefault();
    if (required && !reason.trim()) {
      setError(t('reason.required', 'Please give a reason.'));
      return;
    }
    setBusy(true);
    try {
      await onSubmit(reason.trim());
      onClose();
    } catch (failure) {
      setError(failure?.message ?? t('error.title', 'We could not complete that. Please try again.'));
      setBusy(false);
    }
  };

  return (
    <Modal
      open={open}
      onClose={busy ? undefined : onClose}
      size="sm"
      title={title}
      description={message}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button variant={tone === 'danger' ? 'danger' : 'primary'} onClick={submit} loading={busy}>
            {confirmLabel ?? t('common.confirm', 'Confirm')}
          </Button>
        </>
      }
    >
      <form onSubmit={submit} noValidate>
        <Textarea
          label={label ?? t('reason.label', 'Reason')}
          required={required}
          rows={3}
          value={reason}
          maxLength={500}
          onChange={(event) => {
            setReason(event.target.value);
            setError('');
          }}
          error={error}
        />
      </form>
    </Modal>
  );
}
