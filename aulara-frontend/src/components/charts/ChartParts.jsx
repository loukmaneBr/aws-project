import { useState } from 'react';
import { ChartColumn, Table2 } from 'lucide-react';
import { Card, CardHeader } from '@/components/ui/Card';
import { IconButton } from '@/components/ui/Button';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';

/** Hover / focus tooltip shared by every chart. Ink stays neutral; the colour swatch carries identity. */
export function ChartTooltip({ active, payload, label, formatValue = (value) => value, formatLabel }) {
  if (!active || !payload?.length) return null;
  const rows = payload.filter((entry) => entry.value !== undefined && entry.value !== null);
  return (
    <div className="min-w-[9rem] rounded-lg border border-slate-100 bg-surface px-3 py-2.5 text-xs shadow-soft-lg">
      {(label !== undefined || rows[0]?.payload?.name) && (
        <p className="mb-1.5 font-semibold text-slate-900">{formatLabel ? formatLabel(label) : (label ?? rows[0].payload.name)}</p>
      )}
      <ul className="space-y-1">
        {rows.map((entry) => (
          <li key={entry.dataKey ?? entry.name} className="flex items-center justify-between gap-4 text-slate-600">
            <span className="flex items-center gap-1.5">
              <span className="h-2 w-2 rounded-full" style={{ backgroundColor: entry.color ?? entry.payload?.fill }} aria-hidden="true" />
              {entry.name}
            </span>
            <span className="font-semibold text-slate-900">{formatValue(entry.value, entry)}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

/** Legend for two or more series. Labels use text colours; the swatch beside them carries the series colour. */
export function ChartLegend({ items, className }) {
  return (
    <ul className={cn('flex flex-wrap items-center gap-x-5 gap-y-2 text-xs text-slate-600', className)}>
      {items.map((item) => (
        <li key={item.label} className="flex items-center gap-2">
          <span className="h-2.5 w-2.5 shrink-0 rounded-full" style={{ backgroundColor: item.color }} aria-hidden="true" />
          <span>{item.label}</span>
          {item.value !== undefined && <span className="font-semibold text-slate-900">{item.value}</span>}
        </li>
      ))}
    </ul>
  );
}

/** Table twin of a chart — every value stays reachable without hover or colour. */
function ChartTable({ headers, rows }) {
  return (
    <div className="max-h-72 overflow-auto rounded-lg border border-slate-100">
      <table className="w-full text-start text-sm">
        <thead className="sticky top-0 bg-surface-muted text-xs font-semibold text-slate-500">
          <tr>
            {headers.map((header) => (
              <th key={header} scope="col" className="px-3 py-2 text-start">
                {header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100 text-slate-700">
          {rows.map((row, index) => (
            <tr key={index}>
              {row.map((cell, i) => (
                <td key={i} className={cn('px-3 py-2', i > 0 && 'tabular-nums')}>
                  {cell}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/**
 * Card wrapper for a chart: title, optional controls, legend (2+ series) and a chart/table toggle.
 * The plot area gets an explicit height that already includes the axis labels.
 */
export function ChartCard({ title, description, actions, legend, table, height = 288, className, children }) {
  const { t } = useI18n();
  const [view, setView] = useState('chart');
  const showTable = table && view === 'table';

  return (
    <Card className={className}>
      <CardHeader
        title={title}
        description={description}
        action={
          <div className="flex items-center gap-2">
            {actions}
            {table && (
              <IconButton
                label={showTable ? t('chart.viewChart', 'View as chart') : t('chart.viewTable', 'View as table')}
                icon={showTable ? ChartColumn : Table2}
                onClick={() => setView(showTable ? 'chart' : 'table')}
              />
            )}
          </div>
        }
      />
      {legend?.length > 1 && !showTable && <ChartLegend items={legend} className="mb-4" />}
      {showTable ? (
        <ChartTable headers={table.headers} rows={table.rows} />
      ) : (
        <div style={{ height }} className="w-full">
          {children}
        </div>
      )}
    </Card>
  );
}
