const pad = (n) => String(n).padStart(2, '0');

export const toISO = (date) => `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;

/** Parses YYYY-MM-DD at local noon so DST / timezone shifts never change the day. */
export const parseISO = (iso) => new Date(`${iso.slice(0, 10)}T12:00:00`);

export const todayISO = () => toISO(new Date());

export function addDays(iso, amount) {
  const date = parseISO(iso);
  date.setDate(date.getDate() + amount);
  return toISO(date);
}

export const daysBetween = (from, to) => Math.round((parseISO(to) - parseISO(from)) / 86400000);

export function isWeekend(iso) {
  const day = parseISO(iso).getDay();
  return day === 0 || day === 6;
}

/** Monday = 0 … Sunday = 6 */
export const weekdayIndex = (iso) => (parseISO(iso).getDay() + 6) % 7;

/** The Monday of the week `iso` falls in. */
export const mondayOf = (iso) => addDays(iso, -weekdayIndex(iso));

/** The first day of `iso`'s month. */
export const monthStart = (iso) => `${iso.slice(0, 7)}-01`;

/** The first day of the month `amount` months away from `iso`'s. */
export function addMonths(iso, amount) {
  const date = parseISO(monthStart(iso));
  date.setMonth(date.getMonth() + amount);
  return toISO(date);
}

/** The `count` school days (Mon–Fri) before `from`, most recent first. */
export function previousSchoolDays(count, from = todayISO()) {
  const days = [];
  let cursor = from;
  while (days.length < count) {
    cursor = addDays(cursor, -1);
    if (!isWeekend(cursor)) days.push(cursor);
  }
  return days;
}

export const hoursAgo = (hours) => new Date(Date.now() - hours * 3600000).toISOString();
export const daysAgoISO = (days) => addDays(todayISO(), -days);
export const monthKey = (iso) => iso.slice(0, 7);
