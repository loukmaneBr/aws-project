import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { Building2, Check, ChevronDown, Search, X } from 'lucide-react';
import { Field } from '@/components/ui/Input';
import { useClickOutside } from '@/hooks/useClickOutside';
import { useI18n } from '@/hooks/useI18n';
import { PLATFORM_SLUG } from '@/utils/constants';
import { cn } from '@/utils/cn';
import { slugify } from '@/utils/format';

/**
 * The required "School" field of the sign-in forms (see useSchoolChoice) — a typeahead: type a name or city and
 * pick from the matches, rather than scrolling a plain dropdown (the list only grows). Options are the API's live
 * schools as "Name — City"; `allowPlatform` adds the platform operator's choice. Shows why the current choice
 * cannot be used (the directory failed to load, or the linked school is not available) and offers a retry.
 *
 * A school reached by direct link (`?school=<slug>`) is not necessarily in the browsable list — it may have
 * stayed out of the public directory on purpose — so its option is added on the fly when it is not already there,
 * the same way the old `<select>` version had to.
 *
 * The same goes for a private school typed into the field: it is never listed (that is what private means), but its
 * name or address is not thrown away either — text that matches no listed school is looked up as the school's
 * address, and the field keeps what was typed whether or not it resolves.
 */
export function SchoolSelect({ choice, error: formError, onChange, allowPlatform = true }) {
  const { t } = useI18n();
  const id = useId();
  const rootRef = useRef(null);
  const { schools, loading, error, reload, reloadLookup, unavailable, unreachable, resolveError, selected, school } = choice;
  const pending = loading && schools.length === 0;

  const options = useMemo(() => {
    const list = schools.map((entry) => ({ slug: entry.slug, label: entry.city ? `${entry.name} — ${entry.city}` : entry.name }));
    if (school && !schools.some((entry) => entry.slug === school.slug)) {
      list.unshift({ slug: school.slug, label: school.city ? `${school.name} — ${school.city}` : school.name });
    }
    if (allowPlatform) {
      const label = t('auth.platformOption', 'Aulara platform — Super Admin');
      // Found by "platform" / "super admin", not by the brand name: typing "aulara" must not pick it over a school address.
      list.push({ slug: PLATFORM_SLUG, label, search: label.toLowerCase().replace(/aulara/g, '') });
    }
    return list;
  }, [schools, school, allowPlatform, t]);

  const selectedOption = options.find((option) => option.slug === selected) ?? null;

  const [query, setQuery] = useState(selectedOption?.label ?? '');
  const [open, setOpen] = useState(false);
  const [highlight, setHighlight] = useState(0);
  // What the person typed when it was looked up as a school address (a private school is not in the list), kept to
  // word the "not found" message — and so a name that did not resolve is never wiped out from under them.
  const [typedAddress, setTypedAddress] = useState('');

  // Keep the field's text in sync with the actual choice whenever it changes elsewhere (URL, reload, first load) —
  // but not while the field has focus, so it doesn't yank back a draft the person is still typing, and not while a
  // typed address is being looked up (or did not resolve): the text stays exactly as typed.
  const focused = useRef(false);
  const waitingFor = useRef('');
  useEffect(() => {
    if (waitingFor.current && waitingFor.current === selectedOption?.slug) {
      waitingFor.current = '';
      setQuery(selectedOption.label);
      return;
    }
    if (choice.slug && !choice.platform && !selectedOption) return;
    if (!focused.current) setQuery(selectedOption?.label ?? '');
  }, [selectedOption?.slug, selectedOption?.label]);

  const needle = query.trim().toLowerCase();
  const matches = needle ? options.filter((option) => (option.search ?? option.label.toLowerCase()).includes(needle)) : options;
  const address = slugify(query);

  const pick = (option) => {
    waitingFor.current = '';
    setTypedAddress('');
    onChange(option.slug);
    setQuery(option.label);
    setOpen(false);
  };

  // Looks the typed text up as a school address (`?school=<address>` → publicDirectoryApi.forLogin, which finds any school that
  // is not archived, listed or not). The text stays in the field either way.
  const lookUpAddress = () => {
    if (!address) return;
    waitingFor.current = address;
    setTypedAddress(query.trim());
    onChange(address);
    setOpen(false);
  };

  const revert = () => setQuery(selectedOption?.label ?? '');

  // Leaving the field without choosing. Text the person typed is never thrown away: it is looked up as a school address
  // (a private school's name or address is not in the list) and stays in the field whether or not it resolves. Only
  // Escape cancels the edit and puts the chosen school's name back.
  const cancelled = useRef(false);
  const settle = () => {
    setOpen(false);
    if (cancelled.current) {
      cancelled.current = false;
      revert();
    } else if (!needle || address === selected || query === selectedOption?.label) revert();
    else lookUpAddress();
  };

  useClickOutside(rootRef, settle, open);

  const clear = () => {
    waitingFor.current = '';
    setTypedAddress('');
    onChange('');
    setQuery('');
    setOpen(true);
  };

  const message =
    formError ||
    (unavailable
      ? typedAddress
        ? t('auth.schoolNotFound', 'We could not find "{query}". A private school is found by its address — type it exactly as your school gave it.', { query: typedAddress })
        : t('auth.schoolUnavailable', 'This school is not available. Choose another one.')
      : undefined) ||
    // The lookup failed for a reason other than "no such school": a network failure or a server fault is the server being
    // unreachable, not a missing school (any other refusal, such as a rate limit, shows the server's own sentence).
    (unreachable
      ? resolveError.isNetwork || resolveError.status >= 500
        ? t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.')
        : resolveError.message
      : undefined) ||
    (error ? t('auth.schoolsError', 'We could not load the schools.') : undefined);

  return (
    <div ref={rootRef}>
      <Field label={t('auth.school', 'School')} htmlFor={id} error={message} required>
        <div className="relative">
          <Search className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
          <input
            id={id}
            type="text"
            role="combobox"
            aria-expanded={open}
            aria-controls={`${id}-listbox`}
            aria-autocomplete="list"
            aria-invalid={message ? true : undefined}
            autoComplete="off"
            value={query}
            disabled={pending}
            placeholder={pending ? t('auth.schoolsLoading', 'Loading schools…') : t('auth.selectSchool', "Type your school's name…")}
            onFocus={() => {
              focused.current = true;
              setOpen(true);
            }}
            onBlur={(event) => {
              focused.current = false;
              if (open && !rootRef.current?.contains(event.relatedTarget)) settle();
            }}
            onChange={(event) => {
              cancelled.current = false;
              setQuery(event.target.value);
              setOpen(true);
              setHighlight(0);
              // Editing after a failed lookup drops its error (the choice goes back to "none").
              if (unavailable || unreachable) {
                setTypedAddress('');
                onChange('');
              }
            }}
            onKeyDown={(event) => {
              if (event.key === 'ArrowDown') {
                event.preventDefault();
                setOpen(true);
                setHighlight((value) => Math.min(value + 1, matches.length - 1));
              } else if (event.key === 'ArrowUp') {
                event.preventDefault();
                setHighlight((value) => Math.max(value - 1, 0));
              } else if (event.key === 'Enter') {
                event.preventDefault();
                if (matches[highlight]) pick(matches[highlight]);
                else if (address) lookUpAddress();
              } else if (event.key === 'Escape') {
                cancelled.current = true; // useClickOutside runs settle() for Escape right after this handler
              }
            }}
            className={cn(
              'block w-full rounded-lg border bg-surface py-2.5 pe-10 ps-10 text-sm text-slate-900 shadow-sm transition placeholder:text-slate-500 focus:border-primary-500 focus:outline-none focus:ring-2 focus:ring-primary-500/30 disabled:cursor-not-allowed disabled:bg-slate-50 disabled:text-slate-500',
              message ? 'border-danger-400 focus:border-danger-500 focus:ring-danger-500/30' : 'border-slate-300',
            )}
          />
          {query && !pending ? (
            <button
              type="button"
              onMouseDown={(event) => event.preventDefault()}
              onClick={clear}
              aria-label={t('common.clear', 'Clear')}
              className="absolute end-2.5 top-1/2 grid h-6 w-6 -translate-y-1/2 place-items-center rounded-full text-slate-400 hover:bg-slate-100 hover:text-slate-700"
            >
              <X className="h-3.5 w-3.5" aria-hidden="true" />
            </button>
          ) : (
            <ChevronDown className="pointer-events-none absolute end-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
          )}
        </div>

        {/* No list when nothing matches: the text may be a private school's name or address, looked up when the field is left. */}
        {open && !pending && matches.length > 0 && (
          <ul id={`${id}-listbox`} role="listbox" aria-label={t('auth.school', 'School')} className="mt-2 max-h-64 overflow-auto rounded-lg border border-slate-200 bg-surface p-1 shadow-soft-lg">
            {matches.map((option, index) => (
              <li key={option.slug} role="option" aria-selected={option.slug === selected}>
                <button
                  type="button"
                  onMouseDown={(event) => event.preventDefault()}
                  onClick={() => pick(option)}
                  onMouseEnter={() => setHighlight(index)}
                  className={cn(
                    'flex w-full items-center gap-2.5 rounded-md px-3 py-2 text-start text-sm',
                    index === highlight ? 'bg-primary-50 text-primary-900 dark:bg-primary-500/10 dark:text-primary-200' : 'text-slate-700 hover:bg-slate-50',
                  )}
                >
                  <Building2 className="h-4 w-4 shrink-0 text-slate-400" aria-hidden="true" />
                  <span className="min-w-0 flex-1 truncate">{option.label}</span>
                  {option.slug === selected && <Check className="h-4 w-4 shrink-0 text-primary-600" aria-hidden="true" />}
                </button>
              </li>
            ))}
          </ul>
        )}
      </Field>
      {(error || unreachable) && (
        <button
          type="button"
          onClick={() => {
            if (error) reload();
            if (unreachable) reloadLookup();
          }}
          className="mt-2 text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300"
        >
          {t('common.retry', 'Try again')}
        </button>
      )}
    </div>
  );
}
