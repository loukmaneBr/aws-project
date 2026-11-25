import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { ChartTooltip } from './ChartParts';
import { chartColors, seriesColor } from '@/theme/chartTheme';

const TICK = { fill: chartColors.tick, fontSize: 12 };

/**
 * Bar / column chart — bars are capped at 24px with a 4px rounded data end and square baseline.
 * Stacked segments are separated by a 2px surface-colour gap, never a coloured border.
 * A single series always uses the brand colour; do not colour nominal bars by value. `wholeNumbers` keeps the value axis on whole
 * numbers (for counts of things: sessions, students).
 */
export function BarsChart({ data, xKey, series, layout = 'horizontal', stacked = false, formatValue, formatLabel, yDomain, yTickFormatter, yAxisWidth, wholeNumbers = false }) {
  const vertical = layout === 'vertical';
  return (
    <ResponsiveContainer width="100%" height="100%">
      <BarChart data={data} layout={layout} margin={{ top: 8, right: 12, left: 0, bottom: 0 }} barCategoryGap="30%" barGap={2}>
        <CartesianGrid horizontal={!vertical} vertical={vertical} stroke={chartColors.grid} />
        {vertical ? (
          <>
            <XAxis type="number" tickLine={false} axisLine={false} tick={TICK} domain={yDomain} tickFormatter={yTickFormatter} />
            <YAxis type="category" dataKey={xKey} tickLine={false} axisLine={{ stroke: chartColors.axis }} tick={TICK} width={yAxisWidth ?? 96} />
          </>
        ) : (
          <>
            <XAxis dataKey={xKey} tickLine={false} axisLine={{ stroke: chartColors.axis }} tick={TICK} tickMargin={10} minTickGap={12} />
            <YAxis tickLine={false} axisLine={false} tick={TICK} width={yAxisWidth ?? 44} domain={yDomain} tickFormatter={yTickFormatter} allowDecimals={!wholeNumbers} />
          </>
        )}
        <Tooltip
          content={<ChartTooltip formatValue={formatValue} formatLabel={formatLabel} />}
          cursor={{ fill: chartColors.primaryWash, opacity: 0.5 }}
        />
        {series.map((entry, index) => {
          const isLast = index === series.length - 1;
          const rounded = stacked ? isLast : true;
          const radius = !rounded ? 0 : vertical ? [0, 4, 4, 0] : [4, 4, 0, 0];
          return (
            <Bar
              key={entry.key}
              dataKey={entry.key}
              name={entry.label}
              fill={entry.color ?? seriesColor(index)}
              stackId={stacked ? 'stack' : undefined}
              radius={radius}
              maxBarSize={24}
              stroke={stacked ? chartColors.surface : undefined}
              strokeWidth={stacked ? 2 : 0}
            />
          );
        })}
      </BarChart>
    </ResponsiveContainer>
  );
}
