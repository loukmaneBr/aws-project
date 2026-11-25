import { useEffect, useId, useState } from 'react';
import { Search, UserPlus, X } from 'lucide-react';
import { userAdminApi } from '@/api/userAdminApi';
import { Avatar } from '@/components/ui/Avatar';
import { Field } from '@/components/ui/Input';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';

/**
 * Chooses the guardians of a minor student: parents already in the school, found by name or email as you type (the
 * server searches; only active parents are offered). `value` is `[{ id, name, email }]`; `onChange` gets the new list.
 */
export function GuardianPicker({ value, onChange, error, disabled }) {
  const { t } = useI18n();
  const id = useId();
  const [q, setQ] = useState('');
  const [state, setState] = useState({ results: null, loading: false, failed: false });

  useEffect(() => {
    if (q.trim().length < 2) {
      setState({ results: null, loading: false, failed: false });
      return undefined;
    }
    const controller = new AbortController();
    const timer = setTimeout(async () => {
      setState((current) => ({ ...current, loading: true, failed: false }));
      try {
        const page = await userAdminApi.search({ role: 'PARENT', status: 'ACTIVE', q: q.trim(), size: 6 }, { signal: controller.signal });
        setState({ results: page.content, loading: false, failed: false });
      } catch (caught) {
        if (caught?.name !== 'AbortError') setState({ results: null, loading: false, failed: true });
      }
    }, 250);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [q]);

  const chosen = new Set(value.map((entry) => entry.id));
  const offered = (state.results ?? []).filter((entry) => !chosen.has(entry.id));

  const add = (parent) => {
    onChange([...value, { id: parent.id, name: parent.name, email: parent.email }]);
    setQ('');
  };

  return (
    <Field label={t('users.guardians', 'Guardians')} htmlFor={id} error={error} hint={t('users.guardiansHint', 'Parents already in your school. A minor needs at least one; they reach the child’s records.')} required>
      <ul className="mb-2 flex flex-wrap gap-2" aria-label={t('users.chosenGuardians', 'Chosen guardians')}>
        {value.map((guardian) => (
          <li key={guardian.id} className="flex items-center gap-2 rounded-full bg-slate-100 py-1 pe-2 ps-1 text-sm text-slate-800">
            <Avatar name={guardian.name} size="xs" />
            <span className="max-w-[12rem] truncate">{guardian.name}</span>
            {!disabled && (
              <button
                type="button"
                onClick={() => onChange(value.filter((entry) => entry.id !== guardian.id))}
                aria-label={t('users.removeGuardian', 'Remove {name}', { name: guardian.name })}
                className="grid h-5 w-5 place-items-center rounded-full text-slate-500 hover:bg-slate-200 hover:text-slate-900"
              >
                <X className="h-3.5 w-3.5" aria-hidden="true" />
              </button>
            )}
          </li>
        ))}
      </ul>
      {!disabled && (
        <div>
          <div className="relative">
            <Search className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
            <input
              id={id}
              type="search"
              value={q}
              onChange={(event) => setQ(event.target.value)}
              placeholder={t('users.findParent', 'Find a parent by name or email…')}
              autoComplete="off"
              aria-invalid={error ? true : undefined}
              className={cn(
                'block w-full rounded-lg border bg-surface py-2.5 pe-3.5 ps-10 text-sm text-slate-900 shadow-sm placeholder:text-slate-500 focus:border-primary-500 focus:outline-none focus:ring-2 focus:ring-primary-500/30',
                error ? 'border-danger-400' : 'border-slate-300',
              )}
            />
          </div>
          {q.trim().length >= 2 && (
            <div className="mt-2 rounded-lg border border-slate-200 bg-surface p-1 shadow-sm" role="listbox" aria-label={t('users.parentResults', 'Matching parents')}>
              {state.loading ? (
                <p className="px-3 py-2 text-sm text-slate-500" role="status">
                  {t('common.loading', 'Loading')}…
                </p>
              ) : state.failed ? (
                <p className="px-3 py-2 text-sm text-danger-700 dark:text-danger-300" role="alert">
                  {t('users.parentSearchFailed', 'The search failed. Try again.')}
                </p>
              ) : offered.length === 0 ? (
                <p className="px-3 py-2 text-sm text-slate-500">{t('users.noParents', 'No matching parent. Add the parent first, then come back.')}</p>
              ) : (
                offered.map((parent) => (
                  <button
                    key={parent.id}
                    type="button"
                    role="option"
                    aria-selected="false"
                    onClick={() => add(parent)}
                    className="flex w-full items-center gap-3 rounded-md px-3 py-2 text-start text-sm hover:bg-slate-50 focus-visible:bg-slate-50"
                  >
                    <UserPlus className="h-4 w-4 shrink-0 text-primary-600" aria-hidden="true" />
                    <span className="min-w-0">
                      <span className="block truncate font-medium text-slate-900">{parent.name}</span>
                      <span className="block truncate text-xs text-slate-500" dir="ltr">
                        {parent.email}
                      </span>
                    </span>
                  </button>
                ))
              )}
            </div>
          )}
        </div>
      )}
    </Field>
  );
}
