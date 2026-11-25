import { createContext, useCallback, useEffect, useMemo, useState } from 'react';
import { STORAGE_KEYS } from '@/utils/constants';
import { readStorage, writeStorage } from '@/utils/storage';

export const ColorSchemeContext = createContext(null);

const QUERY = '(prefers-color-scheme: dark)';
const systemScheme = () => (typeof window !== 'undefined' && window.matchMedia?.(QUERY).matches ? 'dark' : 'light');

/**
 * Light / dark mode. The choice is `preference`: 'light', 'dark' or 'system' (the default — follows the
 * operating system until the user picks one). It is stored in localStorage and applied as `data-scheme` on
 * <html>, which is what Tailwind's `dark:` variant and the dark tokens in styles/tokens.css key off.
 * (index.html sets the same attribute before first paint so there is no flash.)
 *
 * Not to be confused with the *school theme* (a school's own primary colour): the two are independent.
 */
export function ColorSchemeProvider({ children }) {
  const [preference, setPreferenceState] = useState(() => {
    const saved = readStorage(STORAGE_KEYS.scheme);
    return saved === 'light' || saved === 'dark' ? saved : 'system';
  });
  const [system, setSystem] = useState(systemScheme);
  const scheme = preference === 'system' ? system : preference;

  useEffect(() => {
    const media = window.matchMedia?.(QUERY);
    if (!media) return undefined;
    const onChange = (event) => setSystem(event.matches ? 'dark' : 'light');
    media.addEventListener('change', onChange);
    return () => media.removeEventListener('change', onChange);
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    root.dataset.scheme = scheme;
    root.style.colorScheme = scheme;
  }, [scheme]);

  const setPreference = useCallback((value) => {
    setPreferenceState(value);
    writeStorage(STORAGE_KEYS.scheme, value === 'light' || value === 'dark' ? value : null);
  }, []);

  const toggle = useCallback(() => setPreference(scheme === 'dark' ? 'light' : 'dark'), [scheme, setPreference]);

  const value = useMemo(() => ({ preference, scheme, isDark: scheme === 'dark', setPreference, toggle }), [preference, scheme, setPreference, toggle]);

  return <ColorSchemeContext.Provider value={value}>{children}</ColorSchemeContext.Provider>;
}
