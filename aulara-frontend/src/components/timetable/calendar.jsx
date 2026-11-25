import { useMemo } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { useSessionsBetween } from '@/hooks/useSessionsBetween';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';
import { addDays, addMonths, mondayOf, monthStart, todayISO, weekdayIndex } from '@/utils/dates';
import { sessionStatusLabels } from '@/utils/labels';

export { useSessionsBetween };

const HOUR_PX = 56;
const MONTH_CHIPS = 3;

/** How a session looks on the calendar, by status (the same four the list used as badges). */
const TONE = {
  PLANNED: 'border-primary-300 bg-primary-50 text-primary-900 hover:bg-primary-100 dark:border-primary-500/40 dark:bg-primary-500/10 dark:text-primary-100 dark:hover:bg-primary-500/20',
  COMPLETED: 'border-slate-200 bg-slate-100 text-slate-600 hover:bg-slate-200 dark:border-slate-600/40 dark:bg-slate-500/10 dark:text-slate-300 dark:hover:bg-slate-500/20',
  CANCELLED: 'border-danger-200 bg-danger-50 text-danger-800 line-through hover:bg-danger-100 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200 dark:hover:bg-danger-500/20',
  RESCHEDULED: 'border-warning-200 bg-warning-50 text-warning-900 hover:bg-warning-100 dark:border-warning-500/30 dark:bg-warning-500/10 dark:text-warning-200 dark:hover:bg-warning-500/20',
};
const toneOf = (status) => TONE[status] ?? TONE.PLANNED;

const dayOf = (session) => session.startTime.slice(0, 10);
const minutesOf = (iso) => Number(iso.slice(11, 13)) * 60 + Number(iso.slice(14, 16));

/**
 * The dates a calendar view covers, `to` exclusive: a month is the six Monday-first weeks around it (so the days of the
 * neighbouring months that fill the first and last rows are real sessions too), a week is Monday to Sunday.
 */
export function calendarRange(mode, anchor) {
  if (mode === 'week') {
    const from = mondayOf(anchor);
    return { from, to: addDays(from, 7) };
  }
  const from = mondayOf(monthStart(anchor));
  return { from, to: addDays(from, 42) };
}

/** Previous / today / next, what is being shown, and the Month / Week switch; `actions` sit beside the switch. */
export function CalendarToolbar({ mode, onMode, anchor, onAnchor, actions }) {
  const { t, formatDate } = useI18n();
  const { from, to } = calendarRange(mode, anchor);
  const step = (direction) => onAnchor(mode === 'week' ? addDays(anchor, direction * 7) : addMonths(anchor, direction));
  const title = mode === 'week'
    ? `${formatDate(from, { day: 'numeric', month: 'short' })} – ${formatDate(addDays(to, -1), { day: 'numeric', month: 'short', year: 'numeric' })}`
    : formatDate(anchor, { month: 'long', year: 'numeric' });

  return (
    <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
      <div className="flex items-center gap-2">
        <Button variant="outline" size="sm" icon={ChevronLeft} onClick={() => step(-1)} aria-label={mode === 'week' ? t('timetable.prevWeek', 'Previous week') : t('timetable.prevMonth', 'Previous month')} />
        <Button variant="outline" size="sm" onClick={() => onAnchor(todayISO())}>
          {t('timetable.today', 'Today')}
        </Button>
        <Button variant="outline" size="sm" icon={ChevronRight} onClick={() => step(1)} aria-label={mode === 'week' ? t('timetable.nextWeek', 'Next week') : t('timetable.nextMonth', 'Next month')} />
        <h2 className="ms-1 text-base font-semibold text-slate-900" dir="ltr" aria-live="polite">
          {title}
        </h2>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        {actions}
        <div role="group" aria-label={t('timetable.calendarView', 'Calendar view')} className="inline-flex rounded-lg border border-slate-200 bg-surface p-0.5">
          {[
            ['month', t('timetable.monthView', 'Month')],
            ['week', t('timetable.weekView', 'Week')],
          ].map(([value, label]) => (
            <button
              key={value}
              type="button"
              aria-pressed={mode === value}
              onClick={() => onMode(value)}
              className={cn(
                'rounded-md px-3 py-1.5 text-sm font-medium transition',
                mode === value ? 'bg-primary-50 text-primary-800 dark:bg-primary-500/15 dark:text-primary-200' : 'text-slate-600 hover:bg-slate-50',
              )}
            >
              {label}
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}

/**
 * The sessions as a calendar. `mode` is 'month' (a day grid, a few sessions per day) or 'week' (a time grid, each session a
 * block as tall as it lasts); `anchor` is any date inside what is shown. `title(session)` and `detail(session)` say what a
 * session is and, optionally, with whom; `onSelect(session)` opens it; `onPickDay(date)` is a click on a day of the month.
 * Saturday and Sunday are left out unless something is scheduled on them, as a school week usually ends on Friday.
 */
export function SessionCalendar({ mode, anchor, sessions, loading, title, detail, onSelect, onPickDay }) {
  const { from } = calendarRange(mode, anchor);
  const showWeekend = sessions.some((session) => weekdayIndex(dayOf(session)) >= 5);
  const common = { sessions, showWeekend, title, detail, onSelect };
  return (
    <div aria-busy={loading || undefined} className={cn('transition-opacity', loading && 'opacity-60')}>
      {mode === 'week' ? <WeekGrid from={from} {...common} /> : <MonthGrid from={from} anchor={anchor} onPickDay={onPickDay} {...common} />}
    </div>
  );
}

function useDayHeaders(from, count) {
  const { formatDate } = useI18n();
  return Array.from({ length: count }, (_, index) => formatDate(addDays(from, index), { weekday: 'short' }));
}

function MonthGrid({ from, anchor, sessions, showWeekend, title, onSelect, onPickDay }) {
  const { t, formatDate } = useI18n();
  const today = todayISO();
  const columns = showWeekend ? 7 : 5;
  const headers = useDayHeaders(from, columns);
  const month = anchor.slice(0, 7);
  const statuses = sessionStatusLabels(t);

  const byDay = useMemo(() => {
    const map = new Map();
    for (const session of [...sessions].sort((a, b) => a.startTime.localeCompare(b.startTime))) {
      const key = dayOf(session);
      map.set(key, [...(map.get(key) ?? []), session]);
    }
    return map;
  }, [sessions]);

  // Six Monday-first weeks, minus a last one that only holds days of the next month.
  const weeks = Array.from({ length: 6 }, (_, week) => Array.from({ length: columns }, (_, day) => addDays(from, week * 7 + day))).filter((days, index) => index < 5 || days.some((date) => date.slice(0, 7) === month));

  return (
    <div className="overflow-x-auto rounded-xl border border-slate-200 bg-surface">
      <div className="min-w-[640px]">
        <div className={cn('grid border-b border-slate-200 bg-slate-50 text-[13px] font-semibold text-slate-500', columns === 7 ? 'grid-cols-7' : 'grid-cols-5')}>
          {headers.map((label, index) => (
            <div key={index} className="px-2 py-2 text-center">
              {label}
            </div>
          ))}
        </div>
        {weeks.map((days, row) => (
          <div key={days[0]} className={cn('grid', columns === 7 ? 'grid-cols-7' : 'grid-cols-5', row > 0 && 'border-t border-slate-200')}>
            {days.map((date, column) => {
              const list = byDay.get(date) ?? [];
              const inMonth = date.slice(0, 7) === month;
              return (
                <div key={date} className={cn('min-h-[104px] min-w-0 p-1.5', column > 0 && 'border-s border-slate-200', !inMonth && 'bg-slate-50/60 dark:bg-slate-500/5')}>
                  <button
                    type="button"
                    onClick={() => onPickDay(date)}
                    aria-label={formatDate(date, { weekday: 'long', day: 'numeric', month: 'long' })}
                    className={cn(
                      'mb-1 grid h-6 min-w-[1.5rem] place-items-center rounded-full px-1 text-xs font-semibold',
                      date === today ? 'bg-primary-600 text-white' : inMonth ? 'text-slate-700 hover:bg-slate-100' : 'text-slate-400 hover:bg-slate-100',
                    )}
                  >
                    {Number(date.slice(8, 10))}
                  </button>
                  <ul className="space-y-1">
                    {list.slice(0, MONTH_CHIPS).map((session) => (
                      <li key={session.id}>
                        <button
                          type="button"
                          onClick={() => onSelect(session)}
                          title={`${title(session)} · ${statuses[session.status] ?? session.status}`}
                          className={cn('flex w-full min-w-0 items-center gap-1 rounded border px-1.5 py-0.5 text-start text-xs transition', toneOf(session.status))}
                        >
                          <span dir="ltr" className="shrink-0 font-semibold">
                            {formatDate(session.startTime, { hour: '2-digit', minute: '2-digit' })}
                          </span>
                          <span className="truncate">{title(session)}</span>
                        </button>
                      </li>
                    ))}
                  </ul>
                  {list.length > MONTH_CHIPS && (
                    <button type="button" onClick={() => onPickDay(date)} className="mt-1 px-1 text-xs font-medium text-primary-700 hover:underline dark:text-primary-300">
                      {t('timetable.more', '+{count} more', { count: list.length - MONTH_CHIPS })}
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        ))}
      </div>
    </div>
  );
}

/** Side-by-side lanes for sessions that overlap in time, so none hides another. */
function layoutDay(list) {
  const items = [...list]
    .sort((a, b) => a.startTime.localeCompare(b.startTime))
    .map((session) => {
      const start = minutesOf(session.startTime);
      const end = dayOf(session) === session.endTime.slice(0, 10) ? minutesOf(session.endTime) : 24 * 60;
      return { session, start, end: Math.max(end, start + 30) };
    });
  const placed = [];
  let cluster = [];
  let clusterEnd = -1;
  const flush = () => {
    const lanes = [];
    for (const item of cluster) {
      let lane = lanes.findIndex((end) => end <= item.start);
      if (lane === -1) lane = lanes.length;
      lanes[lane] = item.end;
      item.lane = lane;
    }
    for (const item of cluster) placed.push({ ...item, lanes: lanes.length });
    cluster = [];
    clusterEnd = -1;
  };
  for (const item of items) {
    if (cluster.length && item.start >= clusterEnd) flush();
    cluster.push(item);
    clusterEnd = Math.max(clusterEnd, item.end);
  }
  flush();
  return placed;
}

function WeekGrid({ from, sessions, showWeekend, title, detail, onSelect }) {
  const { t, formatDate } = useI18n();
  const today = todayISO();
  const columns = showWeekend ? 7 : 5;
  const days = Array.from({ length: columns }, (_, index) => addDays(from, index));
  const statuses = sessionStatusLabels(t);
  const time = (iso) => formatDate(iso, { hour: '2-digit', minute: '2-digit' });

  const visible = sessions.filter((session) => days.includes(dayOf(session)));
  const startHour = Math.max(0, Math.min(7, ...visible.map((session) => Math.floor(minutesOf(session.startTime) / 60))));
  const endHour = Math.min(24, Math.max(19, ...visible.map((session) => Math.ceil(minutesOf(session.endTime) / 60))));
  const hours = Array.from({ length: endHour - startHour }, (_, index) => startHour + index);
  const height = hours.length * HOUR_PX;

  return (
    <div className="overflow-x-auto rounded-xl border border-slate-200 bg-surface">
      <div className="min-w-[720px]">
        <div className="grid border-b border-slate-200 bg-slate-50" style={{ gridTemplateColumns: `3.5rem repeat(${columns}, minmax(0, 1fr))` }}>
          <div />
          {days.map((date) => (
            <div key={date} className="border-s border-slate-200 px-2 py-2 text-center">
              <p className="text-[13px] font-semibold text-slate-500">{formatDate(date, { weekday: 'short' })}</p>
              <p className={cn('mx-auto mt-0.5 grid h-7 min-w-[1.75rem] place-items-center rounded-full px-1 text-sm font-semibold', date === today ? 'bg-primary-600 text-white' : 'text-slate-800')}>{Number(date.slice(8, 10))}</p>
            </div>
          ))}
        </div>
        <div className="grid" style={{ gridTemplateColumns: `3.5rem repeat(${columns}, minmax(0, 1fr))` }}>
          <div className="relative" style={{ height }}>
            {hours.map((hour, index) => (
              <span key={hour} dir="ltr" className="absolute end-2 -translate-y-1/2 text-xs text-slate-400" style={{ top: index * HOUR_PX, ...(index === 0 && { transform: 'none' }) }}>
                {String(hour).padStart(2, '0')}:00
              </span>
            ))}
          </div>
          {days.map((date) => (
            <div
              key={date}
              className={cn('relative border-s border-slate-200', date === today && 'bg-primary-50/40 dark:bg-primary-500/5')}
              style={{ height, backgroundImage: 'repeating-linear-gradient(to bottom, transparent 0, transparent 55px, rgb(148 163 184 / 0.25) 55px, rgb(148 163 184 / 0.25) 56px)' }}
            >
              {layoutDay(visible.filter((session) => dayOf(session) === date)).map(({ session, start, end, lane, lanes }) => {
                const extra = detail?.(session);
                const tall = end - start >= 45;
                return (
                  <button
                    key={session.id}
                    type="button"
                    onClick={() => onSelect(session)}
                    aria-label={`${time(session.startTime)} – ${time(session.endTime)}, ${title(session)}, ${statuses[session.status] ?? session.status}`}
                    className={cn('absolute overflow-hidden rounded-md border px-1.5 py-1 text-start text-xs leading-tight shadow-sm transition', toneOf(session.status))}
                    style={{
                      top: ((start - startHour * 60) * HOUR_PX) / 60 + 1,
                      height: Math.max(22, ((end - start) * HOUR_PX) / 60 - 2),
                      insetInlineStart: `calc(${(lane / lanes) * 100}% + 2px)`,
                      width: `calc(${100 / lanes}% - 4px)`,
                    }}
                  >
                    <span dir="ltr" className="block font-semibold">
                      {time(session.startTime)}
                      {tall && ` – ${time(session.endTime)}`}
                    </span>
                    <span className="block truncate font-medium">{title(session)}</span>
                    {tall && extra && <span className="block truncate opacity-80">{extra}</span>}
                  </button>
                );
              })}
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
