import { useEffect, useState } from 'react';
import { useAsync } from './useAsync';

/**
 * State + loading for a table whose data lives on the server (search, filters, sort and paging are all done by the API):
 *
 *   const table = useServerTable((params, signal) => searchSchools(params, { signal }), { pageSize: 10, filters: { status } });
 *   <DataTable data={table.rows} server={table.server} … />
 *
 * `load` receives `{ q, sort: 'field,dir', page (0-based), size, ...filters }`. The search box is debounced, and any change
 * of query, filter or sort returns to the first page. A slow response can never overwrite a newer one (see useAsync).
 */
export function useServerTable(load, { pageSize = 10, initialSort = null, filters = {} } = {}) {
  const [input, setInput] = useState('');
  const [q, setQ] = useState('');
  const [sort, setSort] = useState(initialSort);
  const [page, setPage] = useState(1);
  const filterKey = JSON.stringify(filters);

  useEffect(() => {
    const timer = setTimeout(() => setQ(input.trim()), 300);
    return () => clearTimeout(timer);
  }, [input]);

  useEffect(() => setPage(1), [q, filterKey, sort?.key, sort?.dir]);

  const sortParam = sort ? `${sort.key},${sort.dir}` : undefined;
  const state = useAsync(
    (signal) => load({ q, sort: sortParam, page: page - 1, size: pageSize, ...filters }, signal),
    [q, sortParam, page, pageSize, filterKey],
  );

  const server = {
    query: input,
    onQuery: setInput,
    sort,
    onSort: (key) => setSort((current) => (current?.key === key ? { key, dir: current.dir === 'asc' ? 'desc' : 'asc' } : { key, dir: 'asc' })),
    page,
    pageSize,
    total: state.data?.totalElements ?? 0,
    totalPages: state.data?.totalPages ?? 1,
    onPage: setPage,
    loading: state.loading,
  };

  return { ...state, rows: state.data?.content ?? [], server };
}
