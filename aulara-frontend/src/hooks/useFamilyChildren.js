import { useMemo } from 'react';
import { useTenant } from '@/hooks/useTenant';

/**
 * The child a parent picked in the top bar, shaped like an async load (`{ data, loading, error, reload }`, `data` an array of
 * `{ studentId, name, … }`) so the family pages keep their `AsyncView` and show exactly one child. `data` is `[]` when no
 * child is linked to the account, and for anyone who is not a parent (those pages read their own record instead).
 */
export function useFamilyChildren() {
  const { activeChild, childrenLoading, childrenError, reloadChildren } = useTenant();
  return useMemo(
    () => ({
      data: activeChild ? [activeChild] : childrenLoading ? null : [],
      loading: childrenLoading && !activeChild,
      error: childrenError,
      reload: reloadChildren,
    }),
    [activeChild, childrenLoading, childrenError, reloadChildren],
  );
}
