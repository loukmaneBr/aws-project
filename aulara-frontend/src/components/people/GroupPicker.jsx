import { useMemo, useState } from 'react';
import { Search } from 'lucide-react';
import { Checkbox, Field } from '@/components/ui/Input';
import { Skeleton } from '@/components/ui/Skeleton';
import { useI18n } from '@/hooks/useI18n';

/** A group a student can still be enrolled in: not archived, and with a seat left (capacity is a hard ceiling). */
export const isOpenGroup = (group) => group.status === 'ACTIVE' && group.enrolledCount < group.capacity;

/**
 * The group or groups of a course that a new student joins. `groups` are the groups of the school's courses (`useGroups`: `GET /api/courses`, then each course's
 * groups), each with its `courseName`; only the open ones are offered — an archived or full group would be refused by the server — and they can be
 * searched by group or course name, since a school with many courses has many groups. `value` is the array of chosen group ids (as strings).
 */
export function GroupPicker({ groups, loading, value, onChange, error, extra }) {
  const { t } = useI18n();
  const [q, setQ] = useState('');
  const open = useMemo(() => (groups ?? []).filter(isOpenGroup).sort((a, b) => a.name.localeCompare(b.name)), [groups]);
  const needle = q.trim().toLowerCase();
  const shown = needle ? open.filter((group) => `${group.name} ${group.courseName ?? ''}`.toLowerCase().includes(needle)) : open;
  const toggle = (id) => onChange(value.includes(id) ? value.filter((entry) => entry !== id) : [...value, id]);

  return (
    <Field
      label={t('users.courses', 'Courses')}
      htmlFor="course-picker-search"
      required
      error={error}
      hint={t('users.coursesHint', 'Choose the group or groups this student joins. Only groups with free seats are listed.')}
    >
      {loading ? (
        <Skeleton className="h-28 w-full" />
      ) : open.length === 0 ? (
        <div className="rounded-lg border border-dashed border-slate-300 px-4 py-4 text-sm text-slate-600">{extra ?? t('users.noCourses', 'No group has a free seat. Add a group to a course first, then add the student.')}</div>
      ) : (
        <div className="space-y-2">
          <div className="relative">
            <Search className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
            <input
              id="course-picker-search"
              type="search"
              value={q}
              onChange={(event) => setQ(event.target.value)}
              placeholder={t('users.findCourse', 'Find a group…')}
              className="block w-full rounded-lg border border-slate-300 bg-surface py-2.5 pe-3.5 ps-10 text-sm text-slate-900 shadow-sm placeholder:text-slate-500 focus:border-primary-500 focus:outline-none focus:ring-2 focus:ring-primary-500/30"
            />
          </div>
          <ul role="group" aria-label={t('users.courses', 'Courses')} className="max-h-52 divide-y divide-slate-100 overflow-y-auto rounded-lg border border-slate-200 bg-surface">
            {shown.length === 0 ? (
              <li className="px-3 py-3 text-sm text-slate-500">{t('users.noCourseMatch', 'No group matches your search.')}</li>
            ) : (
              shown.map((group) => {
                const id = String(group.id);
                return (
                  <li key={group.id} className="flex items-center justify-between gap-3 px-3 py-2">
                    <Checkbox
                      checked={value.includes(id)}
                      onChange={() => toggle(id)}
                      label={
                        <span className="min-w-0">
                          <span className="block truncate font-medium text-slate-900">{group.name}</span>
                          {group.courseName && <span className="block truncate text-xs text-slate-500">{group.courseName}</span>}
                        </span>
                      }
                    />
                    <span className="shrink-0 text-xs text-slate-500">{t('users.seatsLeft', '{count} seat(s) left', { count: group.capacity - group.enrolledCount })}</span>
                  </li>
                );
              })
            )}
          </ul>
          <p className="text-xs text-slate-500" aria-live="polite">
            {t('users.coursesSelected', '{count} selected', { count: value.length })}
          </p>
        </div>
      )}
    </Field>
  );
}
