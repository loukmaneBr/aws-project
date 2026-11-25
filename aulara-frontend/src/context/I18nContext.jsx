import { createContext, useCallback, useEffect, useMemo, useState } from 'react';
import { setErrorTranslator } from '@/api/client';
import en from '@/i18n/locales/en';
import fr from '@/i18n/locales/fr';
import ar from '@/i18n/locales/ar';
import { LANGUAGES, STORAGE_KEYS } from '@/utils/constants';
import { readStorage, writeStorage } from '@/utils/storage';
import * as fmt from '@/utils/format';

const DICTIONARIES = { en, fr, ar };

export const I18nContext = createContext(null);

const interpolate = (text, vars) => (vars ? text.replace(/\{(\w+)\}/g, (_, key) => vars[key] ?? '') : text);

/**
 * Lightweight i18n. Usage: t('nav.home', 'Home') or, with variables, t(key, 'Hello {name}', { name }).
 * The English text lives next to the key in the source (and is extracted to locales/en.js by
 * `npm run i18n`); fr/ar dictionaries override it. Missing keys fall back to that English text.
 * Switching to Arabic flips <html dir="rtl">, and the UI is built with logical CSS properties.
 */
export function I18nProvider({ children }) {
  const [lang, setLangState] = useState(() => {
    const saved = readStorage(STORAGE_KEYS.lang);
    return DICTIONARIES[saved] ? saved : 'en';
  });
  const meta = LANGUAGES.find((language) => language.code === lang);

  useEffect(() => {
    document.documentElement.lang = lang;
    document.documentElement.dir = meta.dir;
  }, [lang, meta.dir]);

  const setLang = useCallback((code) => {
    if (!DICTIONARIES[code]) return;
    setLangState(code);
    writeStorage(STORAGE_KEYS.lang, code);
  }, []);

  const t = useCallback(
    (key, fallback, vars) => {
      if (fallback && typeof fallback === 'object') {
        vars = fallback;
        fallback = undefined;
      }
      return interpolate(DICTIONARIES[lang][key] ?? fallback ?? DICTIONARIES.en[key] ?? key, vars);
    },
    [lang],
  );

  // Error sentences produced by the API client (permission, not found, server, network) follow the chosen language.
  useEffect(() => {
    setErrorTranslator(t);
    return () => setErrorTranslator(null);
  }, [t]);

  const value = useMemo(
    () => ({
      lang,
      setLang,
      t,
      dir: meta.dir,
      isRTL: meta.dir === 'rtl',
      languages: LANGUAGES,
      formatDate: (value, options) => fmt.formatDate(value, lang, options),
      formatDateTime: (value) => fmt.formatDateTime(value, lang),
      formatMonth: (value) => fmt.formatMonth(value, lang),
      formatWeekday: (value) => fmt.formatWeekday(value, lang),
      formatCurrency: (amount, currency) => fmt.formatCurrency(amount, currency, lang),
      formatNumber: (value, digits) => fmt.formatNumber(value, lang, digits),
      formatCompact: (value) => fmt.formatCompact(value, lang),
      formatPercent: (value, digits) => fmt.formatPercent(value, lang, digits),
      relativeTime: (value) => fmt.relativeTime(value, lang),
    }),
    [lang, setLang, t, meta.dir],
  );

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}
