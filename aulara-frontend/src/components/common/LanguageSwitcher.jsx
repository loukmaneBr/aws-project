import { ChevronDown, Globe } from 'lucide-react';
import { Dropdown, MenuItem } from '@/components/ui/Dropdown';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';

/**
 * Language switcher (EN / FR / AR). Choosing Arabic flips the whole UI to RTL.
 * `segmented` is a three-button toggle; `menu` is a compact dropdown for tight toolbars.
 */
export function LanguageSwitcher({ variant = 'segmented', className }) {
  const { lang, setLang, languages, t } = useI18n();
  const current = languages.find((language) => language.code === lang);

  if (variant === 'menu') {
    return (
      <Dropdown
        label={t('nav.language', 'Language')}
        className={className}
        buttonClassName="flex h-9 items-center gap-1.5 rounded-lg px-2.5 text-sm font-medium text-slate-600 transition hover:bg-slate-100 hover:text-slate-900"
        trigger={
          <>
            <Globe className="h-4 w-4" aria-hidden="true" />
            <span>{current.short}</span>
            <ChevronDown className="h-3.5 w-3.5 text-slate-400" aria-hidden="true" />
          </>
        }
      >
        {({ close }) =>
          languages.map((language) => (
            <MenuItem
              key={language.code}
              active={language.code === lang}
              onClick={() => {
                setLang(language.code);
                close();
              }}
            >
              <span lang={language.code}>{language.label}</span>
            </MenuItem>
          ))
        }
      </Dropdown>
    );
  }

  return (
    <div role="group" aria-label={t('nav.language', 'Language')} className={cn('inline-flex rounded-lg bg-slate-100 p-0.5', className)}>
      {languages.map((language) => {
        const active = language.code === lang;
        return (
          <button
            key={language.code}
            type="button"
            lang={language.code}
            aria-pressed={active}
            aria-label={language.label}
            onClick={() => setLang(language.code)}
            className={cn(
              'rounded-md px-2.5 py-1.5 text-xs font-semibold transition focus-visible:ring-2 focus-visible:ring-primary-500',
              active ? 'bg-surface text-primary-700 shadow-sm dark:text-primary-300' : 'text-slate-600 hover:text-slate-900',
            )}
          >
            {language.short}
          </button>
        );
      })}
    </div>
  );
}
