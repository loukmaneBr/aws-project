import { useCallback, useEffect, useState } from 'react';

/**
 * Runs an async loader (an API call) and exposes its lifecycle, so every screen has the same loading / error / empty
 * handling:  const { data, loading, error, reload } = useAsync((signal) => listPublicSchools({}, { signal }), []);
 *
 * The loader receives an AbortSignal that fires when the component unmounts or the deps change, so a slow response
 * can never overwrite a newer one. `loading` is true during the first load and every reload; `data` keeps the last
 * good value while reloading (no flash of empty content).
 */
export function useAsync(load, deps = []) {
  const [state, setState] = useState({ data: null, error: null, loading: true });
  const [version, setVersion] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setState((previous) => ({ data: previous.data, error: null, loading: true }));
    load(controller.signal).then(
      (data) => setState({ data, error: null, loading: false }),
      (error) => {
        if (error?.name === 'AbortError') return;
        setState({ data: null, error, loading: false });
      },
    );
    return () => controller.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, version]);

  const reload = useCallback(() => setVersion((value) => value + 1), []);
  return { ...state, reload };
}
