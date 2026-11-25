import { useEffect } from 'react';

/** Sets document.title as "<title> · Aulara" for the lifetime of the page. `null` leaves the title alone (a page shown inside another page). */
export function usePageTitle(title) {
  useEffect(() => {
    if (title === null) return undefined;
    const previous = document.title;
    document.title = title ? `${title} · Aulara` : 'Aulara — School management platform';
    return () => {
      document.title = previous;
    };
  }, [title]);
}
