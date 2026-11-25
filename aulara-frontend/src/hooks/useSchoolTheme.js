import { useEffect } from 'react';
import { applySchoolTheme, clearSchoolTheme, schoolColor } from '@/theme/schoolTheme';

/**
 * Applies a school's colour as the app's primary while the calling page is mounted.
 * Variables are set on <html>, so portalled UI (modals, toasts) is themed too.
 */
export function useSchoolTheme(school) {
  const hex = schoolColor(school);
  useEffect(() => {
    if (!hex) return undefined;
    applySchoolTheme(hex);
    return clearSchoolTheme;
  }, [hex]);
}
