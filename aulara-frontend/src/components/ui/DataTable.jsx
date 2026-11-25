import { useEffect, useMemo, useState } from 'react';
import { ArrowDown, ArrowUp, ChevronLeft, ChevronRight, ChevronsUpDown, SearchX } from 'lucide-react';
import { Card } from './Card';
import { EmptyState } from './EmptyState';
import { SearchInput } from './Input';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';

/** Page numbers to show: first, last and a window around the current page, with gaps as '…'. */
function pageWindow(current, total) {
  const wanted = [...new Set([1, total, current - 1, current, current + 1])].filter((n) => n >= 1 && n <= total).sort((a, b) => a - b);
  return wanted.flatMap((n, i) => (i > 0 && n - wanted[i - 1] > 1 ? ['…', n] : [n]));
}

const compare = (a, b) =>
  typeof a === 'number' && typeof b === 'number'
    ? a - b
    : String(a ?? '').localeCompare(String(b ?? ''), undefined, { numeric: true, sensitivity: 'base' });

/**
 * Data table with search, sorting and pagination.
 *
 * columns: [{ key, header, render?(row), sortable?, sortValue?(row), className?, headerClassName?, noSearch? }]
 * rowActions: (row) => [{ label, icon, onClick, tone? }]     — icon buttons at the end of each row
 * filters: node rendered next to the search box · toolbar: node aligned to the far side
 * pageResetKey: change it (e.g. when an external filter changes) to jump back to page 1
 * server: { query, onQuery(q), sort, onSort(key), page (1-based), pageSize, total, totalPages, onPage(n), loading }
 *         — the API does the searching, sorting and paging; `data` is then just the current page.
 */
export function DataTable({
  columns,
  data,
  rowKey = 'id',
  caption,
  searchable = true,
  searchPlaceholder,
  searchFields,
  filters,
  toolbar,
  pageSize = 8,
  pageResetKey,
  server,
  initialSort,
  rowActions,
  onRowClick,
  emptyIcon,
  emptyTitle,
  emptyDescription,
  emptyAction,
  dense = false,
  className,
}) {
  const { t, formatNumber } = useI18n();
  const [localQuery, setLocalQuery] = useState('');
  const [localSort, setLocalSort] = useState(initialSort ?? null);
  const [localPage, setLocalPage] = useState(1);
  const query = server ? server.query ?? '' : localQuery;
  const setQuery = server ? server.onQuery : setLocalQuery;
  const sort = server ? server.sort ?? null : localSort;
  const page = server ? server.page : localPage;

  useEffect(() => {
    if (!server) setLocalPage(1);
  }, [server, localQuery, pageResetKey]);

  const filtered = useMemo(() => {
    const needle = query.trim().toLowerCase();
    if (server || !needle) return data;
    const fields = searchFields ?? columns.filter((column) => !column.noSearch).map((column) => column.key);
    return data.filter((row) =>
      fields.some((field) => String((typeof field === 'function' ? field(row) : row[field]) ?? '').toLowerCase().includes(needle)),
    );
  }, [data, query, server, searchFields, columns]);

  const sorted = useMemo(() => {
    if (server || !sort) return filtered;
    const column = columns.find((c) => c.key === sort.key);
    const read = column?.sortValue ?? ((row) => row[sort.key]);
    const direction = sort.dir === 'asc' ? 1 : -1;
    return [...filtered].sort((a, b) => direction * compare(read(a), read(b)));
  }, [filtered, sort, server, columns]);

  const size = server ? server.pageSize : pageSize;
  const total = server ? server.total : sorted.length;
  const pageCount = server ? Math.max(1, server.totalPages) : Math.max(1, Math.ceil(sorted.length / pageSize));
  const current = server ? page : Math.min(page, pageCount);
  const rows = server ? data : sorted.slice((current - 1) * pageSize, current * pageSize);
  const from = total ? (current - 1) * size + 1 : 0;
  const to = server ? Math.min((current - 1) * size + rows.length, total) : Math.min(current * pageSize, sorted.length);
  const setPage = server ? server.onPage : setLocalPage;

  const toggleSort = (key) =>
    server
      ? server.onSort(key)
      : setLocalSort((s) => (s?.key === key ? { key, dir: s.dir === 'asc' ? 'desc' : 'asc' } : { key, dir: 'asc' }));
  const padding = dense ? 'px-4 py-2.5' : 'px-4 py-3.5';
  const hasToolbar = searchable || filters || toolbar;

  return (
    <Card padded={false} className={cn('overflow-hidden', className)}>
      {hasToolbar && (
        <div className="flex flex-col gap-3 border-b border-slate-100 p-4 sm:flex-row sm:items-center">
          {searchable && (
            <SearchInput
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder={searchPlaceholder ?? t('table.search', 'Search…')}
              className="w-full sm:max-w-xs"
            />
          )}
          {filters && <div className="flex flex-1 flex-wrap items-center gap-3">{filters}</div>}
          {toolbar && <div className="flex flex-wrap items-center gap-2 sm:ms-auto">{toolbar}</div>}
        </div>
      )}

      <div className={cn('overflow-x-auto transition-opacity', server?.loading && 'opacity-60')} aria-busy={server?.loading || undefined}>
        <table className="w-full min-w-[42rem] text-start text-sm">
          {caption && <caption className="sr-only">{caption}</caption>}
          <thead className="bg-surface-muted text-[13px] font-semibold text-slate-600">
            <tr>
              {columns.map((column) => {
                const active = sort?.key === column.key;
                return (
                  <th
                    key={column.key}
                    scope="col"
                    aria-sort={active ? (sort.dir === 'asc' ? 'ascending' : 'descending') : undefined}
                    className={cn('whitespace-nowrap px-4 py-3 text-start', column.headerClassName)}
                  >
                    {column.sortable ? (
                      <button
                        type="button"
                        onClick={() => toggleSort(column.key)}
                        className="-mx-1.5 inline-flex items-center gap-1.5 rounded-md px-1.5 py-0.5 transition hover:bg-slate-100 hover:text-slate-800"
                      >
                        {column.header}
                        {active ? (
                          sort.dir === 'asc' ? <ArrowUp className="h-3.5 w-3.5 text-primary-600 dark:text-primary-400" aria-hidden="true" /> : <ArrowDown className="h-3.5 w-3.5 text-primary-600 dark:text-primary-400" aria-hidden="true" />
                        ) : (
                          <ChevronsUpDown className="h-3.5 w-3.5 text-slate-400" aria-hidden="true" />
                        )}
                      </button>
                    ) : (
                      column.header
                    )}
                  </th>
                );
              })}
              {rowActions && (
                <th scope="col" className="px-4 py-3">
                  <span className="sr-only">{t('common.actions', 'Actions')}</span>
                </th>
              )}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {rows.map((row) => (
              <tr
                key={row[rowKey]}
                onClick={onRowClick ? () => onRowClick(row) : undefined}
                onKeyDown={onRowClick ? (event) => event.key === 'Enter' && onRowClick(row) : undefined}
                tabIndex={onRowClick ? 0 : undefined}
                className={cn('transition-colors hover:bg-slate-50/70', onRowClick && 'cursor-pointer')}
              >
                {columns.map((column) => (
                  <td key={column.key} className={cn(padding, 'align-middle text-slate-700', column.className)}>
                    {column.render ? column.render(row) : (row[column.key] ?? '—')}
                  </td>
                ))}
                {rowActions && (
                  <td className={cn(padding, 'align-middle')}>
                    <div className="flex items-center justify-end gap-0.5">
                      {rowActions(row)
                        .filter(Boolean)
                        .map((action) => (
                          <button
                            key={action.label}
                            type="button"
                            title={action.label}
                            aria-label={action.label}
                            onClick={(event) => {
                              event.stopPropagation();
                              action.onClick(row);
                            }}
                            className={cn(
                              'grid h-8 w-8 place-items-center rounded-lg text-slate-500 transition focus-visible:ring-2 focus-visible:ring-primary-500',
                              action.tone === 'danger' ? 'hover:bg-danger-50 hover:text-danger-700 dark:hover:bg-danger-500/10 dark:hover:text-danger-300' : 'hover:bg-slate-100 hover:text-slate-900',
                            )}
                          >
                            <action.icon className="h-4 w-4" aria-hidden="true" />
                          </button>
                        ))}
                    </div>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {total === 0 ? (
        <EmptyState
          icon={query ? SearchX : emptyIcon}
          title={query ? t('table.noResults', 'No results found') : (emptyTitle ?? t('table.empty', 'Nothing here yet'))}
          description={query ? t('table.noResultsHint', 'Try a different search term or clear the filters.') : emptyDescription}
          action={query ? undefined : emptyAction}
        />
      ) : (
        <nav
          aria-label={t('table.pagination', 'Pagination')}
          className="flex flex-col items-center justify-between gap-3 border-t border-slate-100 px-4 py-3 text-sm text-slate-500 sm:flex-row"
        >
          <p>
            {t('table.showing', 'Showing {from}–{to} of {total}', {
              from: formatNumber(from),
              to: formatNumber(to),
              total: formatNumber(total),
            })}
          </p>
          {pageCount > 1 && (
            <div className="flex items-center gap-1">
              <button
                type="button"
                onClick={() => setPage(current - 1)}
                disabled={current === 1}
                aria-label={t('table.previous', 'Previous page')}
                className="grid h-8 w-8 place-items-center rounded-lg text-slate-600 transition hover:bg-slate-100 disabled:opacity-40 disabled:hover:bg-transparent"
              >
                <ChevronLeft className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
              </button>
              {pageWindow(current, pageCount).map((entry, index) =>
                entry === '…' ? (
                  <span key={`gap-${index}`} className="px-1.5 text-slate-400" aria-hidden="true">
                    …
                  </span>
                ) : (
                  <button
                    key={entry}
                    type="button"
                    onClick={() => setPage(entry)}
                    aria-current={entry === current ? 'page' : undefined}
                    aria-label={t('table.page', 'Page {n}', { n: entry })}
                    className={cn(
                      'h-8 min-w-8 rounded-lg px-2 text-sm font-medium transition',
                      entry === current ? 'bg-primary-500 text-primary-on' : 'text-slate-600 hover:bg-slate-100',
                    )}
                  >
                    {formatNumber(entry)}
                  </button>
                ),
              )}
              <button
                type="button"
                onClick={() => setPage(current + 1)}
                disabled={current === pageCount}
                aria-label={t('table.next', 'Next page')}
                className="grid h-8 w-8 place-items-center rounded-lg text-slate-600 transition hover:bg-slate-100 disabled:opacity-40 disabled:hover:bg-transparent"
              >
                <ChevronRight className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
              </button>
            </div>
          )}
        </nav>
      )}
    </Card>
  );
}
