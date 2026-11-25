import { useI18n } from '@/hooks/useI18n';

/**
 * The red answer line of a scheduling form. A 409 `schedule_conflict` names what clashed — the teacher or the room, and the session in the way — so the
 * line says so in words and, where the form has a start time (`onUseTime`), offers the end of the clashing session as another slot. Any other failure shows
 * the backend's own message; a 400 with field errors shows nothing here (the fields carry them). `teacherName` and `roomName` turn the ids into names.
 */
export function ScheduleFailure({ failure, teacherName, roomName, onUseTime }) {
  const { t, formatDate } = useI18n();
  if (!failure || failure.fieldErrors?.length) return null;
  const conflict = failure.scheduleConflict;
  const box = 'rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200';
  if (!conflict) {
    return (
      <p role="alert" className={box}>
        {failure.message}
      </p>
    );
  }
  const day = (iso) => formatDate(iso, { weekday: 'short', day: 'numeric', month: 'short' });
  const time = (iso) => formatDate(iso, { hour: '2-digit', minute: '2-digit' });
  const when = conflict.conflictStart && conflict.conflictEnd ? `${day(conflict.conflictStart)}, ${time(conflict.conflictStart)} – ${time(conflict.conflictEnd)}` : '';
  const isRoom = conflict.resource === 'ROOM';
  const who = isRoom
    ? roomName?.(conflict.resourceId) ?? t('schedule.theRoom', 'The room')
    : teacherName?.(conflict.resourceId) ?? t('schedule.theTeacher', 'The teacher');
  return (
    <p role="alert" className={box}>
      {isRoom
        ? t('schedule.conflictRoom', '{who} is already booked then: {when}. Choose another time.', { who, when })
        : t('schedule.conflictTeacher', '{who} already has a session then: {when}. Choose another time.', { who, when })}
      {onUseTime && conflict.conflictEnd && (
        <>
          {' '}
          <button type="button" className="font-semibold underline" onClick={() => onUseTime(conflict.conflictEnd.slice(0, 16))}>
            {t('schedule.startAfter', 'Start after it ({time})', { time: time(conflict.conflictEnd) })}
          </button>
        </>
      )}
    </p>
  );
}
