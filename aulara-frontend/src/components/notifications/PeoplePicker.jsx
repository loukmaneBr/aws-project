import { useEffect, useState } from 'react';
import { Search, X } from 'lucide-react';
import { Avatar } from '@/components/ui/Avatar';
import { useI18n } from '@/hooks/useI18n';
import { apiRoleLabels } from '@/utils/labels';

/**
 * Find people by name and collect them as chips. Where the names come from is the caller's: `search(q, signal)` answers
 * `[{ id, name, role }]` — today the people search for an administrator's notices — so the picker itself knows nothing about the rules.
 */
export function PeoplePicker({ value, onChange, search, error, label, placeholder }) {
  const { t } = useI18n();
  const roleLabels = apiRoleLabels(t);
  const [q, setQ] = useState('');
  const [results, setResults] = useState(null);
  const query = q.trim();

  useEffect(() => {
    if (query.length < 2) {
      setResults(null);
      return undefined;
    }
    const controller = new AbortController();
    const timer = setTimeout(async () => {
      try {
        setResults(await search(query, controller.signal));
      } catch (failure) {
        if (failure?.name !== 'AbortError') setResults([]);
      }
    }, 250);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [query]);

  const add = (person) => {
    if (!value.some((chosen) => chosen.id === person.id)) onChange([...value, { id: person.id, name: person.name, role: person.role }]);
    setQ('');
  };

  return (
    <div>
      <label className="mb-1.5 block text-sm font-medium text-slate-700" htmlFor="people-picker">
        {label ?? t('notices.people', 'People')}
        <span className="text-danger-600"> *</span>
      </label>
      {value.length > 0 && (
        <ul className="mb-2 flex flex-wrap gap-2">
          {value.map((person) => (
            <li key={person.id} className="inline-flex items-center gap-1.5 rounded-full bg-primary-50 py-1 ps-3 pe-1.5 text-sm text-primary-800 dark:bg-primary-500/10 dark:text-primary-200">
              {person.name}
              <button type="button" onClick={() => onChange(value.filter((chosen) => chosen.id !== person.id))} aria-label={t('common.remove', 'Remove')} className="grid h-5 w-5 place-items-center rounded-full hover:bg-primary-100 dark:hover:bg-primary-500/20">
                <X className="h-3 w-3" aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
      )}
      <div className="relative">
        <Search className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
        <input
          id="people-picker"
          type="search"
          value={q}
          onChange={(event) => setQ(event.target.value)}
          placeholder={placeholder ?? t('notices.findPeople', 'Find a person by name…')}
          className="block w-full rounded-lg border border-slate-300 bg-surface py-2.5 pe-3.5 ps-10 text-sm text-slate-900 shadow-sm placeholder:text-slate-500 focus:border-primary-500 focus:outline-none focus:ring-2 focus:ring-primary-500/30"
        />
      </div>
      {query.length >= 2 && (
        <ul className="mt-2 space-y-1">
          {results === null ? (
            <li className="px-2 py-2 text-sm text-slate-500">{t('common.loading', 'Loading')}…</li>
          ) : results.length === 0 ? (
            <li className="px-2 py-2 text-sm text-slate-500">{t('notices.noPeople', 'No matching person.')}</li>
          ) : (
            results.map((person) => (
              <li key={person.id}>
                <button type="button" onClick={() => add(person)} className="flex w-full items-center gap-3 rounded-lg px-3 py-2 text-start text-sm hover:bg-slate-50">
                  <Avatar name={person.name} size="sm" />
                  <span className="min-w-0">
                    <span className="block truncate font-medium text-slate-900">{person.name}</span>
                    <span className="block truncate text-xs text-slate-500">{roleLabels[person.role] ?? person.role}</span>
                  </span>
                </button>
              </li>
            ))
          )}
        </ul>
      )}
      {error && (
        <p role="alert" className="mt-1.5 text-sm text-danger-700 dark:text-danger-300">
          {error}
        </p>
      )}
    </div>
  );
}
