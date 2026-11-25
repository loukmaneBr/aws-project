import { useEffect, useRef, useSyncExternalStore } from 'react';
import { publicDirectoryApi } from '@/api/publicDirectoryApi';
import { useAsync } from './useAsync';

/**
 * The public directory is a shared store with one entry per search (`q` + `city`), so the screens that show the same search share a single request and a single state
 * (a retry from any of them updates all). The unfiltered entry is also the "catalog": the whole directory the city and level filters are built from. An entry older
 * than 20 s is refreshed the next time a component mounts; a failure is never cached.
 *
 * The SERVER does the search: `q` (name or city) and `city` go to `GET /api/public/schools` with size 50 (its largest page), page 0 first, then every remaining page of
 * that filtered result together. The level filter is the one thing the server does not offer, so the landing section applies it to what came back.
 */
const FRESH_MS = 20_000;
const PAGE_SIZE = 50;
const EVERYTHING = { q: '', city: '' };
const keyOf = ({ q, city }) => `${q.trim()}\u0000${city}`;

const entries = new Map();
const listeners = new Set();

function entry(params) {
  const key = keyOf(params);
  if (!entries.has(key)) {
    entries.set(key, { state: { schools: [], total: 0, loading: true, error: null, loaded: false }, loadedAt: 0, inflight: null });
  }
  return entries.get(key);
}

function emit(target, patch) {
  target.state = { ...target.state, ...patch };
  listeners.forEach((listener) => listener());
}

/** Every listed center matching the search: page 0 says how many pages there are, and the rest are read together. */
async function readDirectory({ q, city }) {
  const first = await publicDirectoryApi.list({ q: q.trim(), city, page: 0, size: PAGE_SIZE });
  const rest = await Promise.all(
    Array.from({ length: Math.max(first.totalPages - 1, 0) }, (_, index) => publicDirectoryApi.list({ q: q.trim(), city, page: index + 1, size: PAGE_SIZE })),
  );
  return { schools: [first, ...rest].flatMap((page) => page.content), total: first.totalElements };
}

function fetchDirectory(params, { force = false } = {}) {
  const target = entry(params);
  if (target.inflight) return target.inflight;
  if (!force && target.state.loaded && Date.now() - target.loadedAt < FRESH_MS) return Promise.resolve();
  emit(target, { loading: true, error: null });
  target.inflight = readDirectory(params)
    .then(({ schools, total }) => {
      target.loadedAt = Date.now();
      emit(target, { schools, total, loading: false, error: null, loaded: true });
    })
    .catch((error) => emit(target, { loading: false, error }))
    .finally(() => {
      target.inflight = null;
    });
  return target.inflight;
}

const subscribe = (listener) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};

/**
 * The public directory for one search (both parts optional): `{ schools, total, loading, error, catalog, reload }`. `schools` is what the server answered for
 * `q` / `city`; while the next search is loading, the previous answer stays on screen. `catalog` is the unfiltered directory (for the filter options).
 */
export function usePublicSchools({ q = '', city = '' } = {}) {
  const params = { q, city };
  const state = useSyncExternalStore(subscribe, () => entry(params).state);
  const everything = useSyncExternalStore(subscribe, () => entry(EVERYTHING).state);
  const settled = useRef(null); // the last answer that finished, shown while the next search loads
  if (state.loaded) settled.current = state;
  const key = keyOf(params);

  useEffect(() => {
    fetchDirectory(EVERYTHING);
    fetchDirectory({ q, city });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);

  const shown = state.loaded || !settled.current ? state : settled.current;
  return {
    schools: shown.schools,
    total: shown.total,
    loading: state.loading,
    error: state.error,
    catalog: everything.schools,
    reload: () => Promise.all([fetchDirectory(EVERYTHING, { force: true }), fetchDirectory({ q, city }, { force: true })]),
  };
}

/** One school's public profile by slug; pass a falsy slug to skip the request. */
export function usePublicSchool(slug) {
  const { data, loading, error, reload } = useAsync(
    (signal) => (slug ? publicDirectoryApi.profile(slug, { signal }) : Promise.resolve(null)),
    [slug],
  );
  return { school: data, loading: Boolean(slug) && loading, error, notFound: Boolean(error?.isNotFound), reload };
}
