import { useState } from 'react';
import { Plus, Trash2 } from 'lucide-react';
import { teacherApi } from '@/api/teacherApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Button } from '@/components/ui/Button';
import { Input, Select } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { dayLabels } from '@/utils/labels';

const DAY_KEYS = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun']; // dayOfWeek 1 … 7
const hhmm = (time) => (time ?? '').slice(0, 5);

/**
 * A teacher's weekly working hours. An owner or administrator edits any teacher's (`teachers` is the list to pick from); a
 * teacher edits their own (`teacherId`). A teacher with no hours at all is available whenever. The server refuses a session
 * outside a teacher's hours ONLY when the deployment setting `aulara.scheduling.enforce-availability` is on (it is off by
 * default, and the UI cannot read it), so the hours are described as recorded, with enforcement conditional.
 */
export function AvailabilityModal({ open, onClose, teacherId = null, teachers = null }) {
  const { t } = useI18n();
  const [picked, setPicked] = useState('');
  const target = teacherId ?? (picked ? Number(picked) : null);

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t('availability.title', 'Working hours')}
      description={t('availability.hint', 'The hours this teacher works. With none set they are available at any time. Sessions outside them are refused only when the school has availability enforcement switched on; otherwise the hours are recorded for reference.')}
    >
      <div className="space-y-4">
        {teachers && (
          <Select
            label={t('classes.teacher', 'Teacher')}
            value={picked}
            onChange={(event) => setPicked(event.target.value)}
            placeholder={t('common.select', 'Select…')}
            options={teachers.map((teacher) => ({ value: String(teacher.id), label: teacher.name }))}
          />
        )}
        {target && <AvailabilityEditor key={target} teacherId={target} onClose={onClose} />}
      </div>
    </Modal>
  );
}

function AvailabilityEditor({ teacherId, onClose }) {
  const { t } = useI18n();
  const toast = useToast();
  const days = dayLabels(t);
  const [slots, setSlots] = useState([]);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [touched, setTouched] = useState(false);

  const loaded = useAsync(async (signal) => {
    const rows = await teacherApi.getAvailability(teacherId, { signal });
    setSlots(rows.map((row) => ({ dayOfWeek: String(row.dayOfWeek), startTime: hhmm(row.startTime), endTime: hhmm(row.endTime) })));
    return rows;
  }, [teacherId]);

  const update = (index, patch) => setSlots((current) => current.map((slot, i) => (i === index ? { ...slot, ...patch } : slot)));
  const invalid = (slot) => !slot.startTime || !slot.endTime || slot.endTime <= slot.startTime;
  const hasInvalid = slots.some(invalid);

  const save = async () => {
    setTouched(true);
    if (hasInvalid) return;
    setBusy(true);
    setFailure(null);
    try {
      await teacherApi.setAvailability(teacherId, {
        slots: slots.map((slot) => ({ dayOfWeek: Number(slot.dayOfWeek), startTime: slot.startTime, endTime: slot.endTime })),
      });
      toast.success(t('availability.saved', 'Working hours saved.'));
      onClose();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  };

  return (
    <AsyncView state={loaded} rows={3}>
      {() => (
        <div className="space-y-3">
          {failure && (
            <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
              {failure.message}
            </p>
          )}
          {slots.length === 0 ? (
            <p className="rounded-lg bg-slate-50 px-4 py-3 text-sm text-slate-600 dark:bg-slate-800/50">{t('availability.none', 'No hours set — available at any time.')}</p>
          ) : (
            <ul className="space-y-2">
              {slots.map((slot, index) => (
                <li key={index} className="grid grid-cols-[1fr_auto] items-end gap-2 sm:grid-cols-[1.4fr_1fr_1fr_auto]">
                  <Select
                    label={index === 0 ? t('templates.weekday', 'Day') : undefined}
                    aria-label={t('templates.weekday', 'Day')}
                    value={slot.dayOfWeek}
                    onChange={(event) => update(index, { dayOfWeek: event.target.value })}
                    options={DAY_KEYS.map((key, i) => ({ value: String(i + 1), label: days[key] }))}
                    wrapperClassName="col-span-2 sm:col-span-1"
                  />
                  <Input
                    label={index === 0 ? t('availability.from', 'From') : undefined}
                    aria-label={t('availability.from', 'From')}
                    type="time"
                    value={slot.startTime}
                    onChange={(event) => update(index, { startTime: event.target.value })}
                    error={touched && invalid(slot) ? t('availability.endAfterStart', 'Must end after it starts.') : undefined}
                  />
                  <Input
                    label={index === 0 ? t('availability.to', 'To') : undefined}
                    aria-label={t('availability.to', 'To')}
                    type="time"
                    value={slot.endTime}
                    onChange={(event) => update(index, { endTime: event.target.value })}
                  />
                  <Button variant="ghost" size="sm" icon={Trash2} aria-label={t('common.remove', 'Remove')} onClick={() => setSlots((current) => current.filter((_, i) => i !== index))} />
                </li>
              ))}
            </ul>
          )}
          <div className="flex flex-wrap items-center justify-between gap-3 pt-2">
            <Button variant="outline" size="sm" icon={Plus} onClick={() => setSlots((current) => [...current, { dayOfWeek: '1', startTime: '08:00', endTime: '12:00' }])}>
              {t('availability.add', 'Add hours')}
            </Button>
            <div className="flex gap-2">
              <Button variant="outline" onClick={onClose} disabled={busy}>
                {t('common.cancel', 'Cancel')}
              </Button>
              <Button onClick={save} loading={busy}>
                {t('common.save', 'Save')}
              </Button>
            </div>
          </div>
        </div>
      )}
    </AsyncView>
  );
}
