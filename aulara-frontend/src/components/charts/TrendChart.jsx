import { Area, AreaChart, CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { ChartTooltip } from './ChartParts';
import { chartColors, seriesColor } from '@/theme/chartTheme';

const TICK = { fill: chartColors.tick, fontSize: 12 };

/**
 * Area / line chart. Thin 2px lines, ~10% area wash, hairline horizontal grid,
 * one y-axis only (two measures of different scale belong in two charts).
 * series: [{ key, label, color? }] — colour defaults to the fixed categorical order.
 */
export function TrendChart({ data, xKey, series, variant = 'area', formatValue, formatLabel, formatTick, yDomain, yTickFormatter }) {
  const Chart = variant === 'area' ? AreaChart : LineChart;
  return (
    <ResponsiveContainer width="100%" height="100%">
      <Chart data={data} margin={{ top: 8, right: 12, left: 0, bottom: 0 }}>
        <CartesianGrid vertical={false} stroke={chartColors.grid} />
        <XAxis
          dataKey={xKey}
          tickLine={false}
          axisLine={{ stroke: chartColors.axis }}
          tick={TICK}
          tickMargin={10}
          minTickGap={18}
          tickFormatter={formatTick}
        />
        <YAxis tickLine={false} axisLine={false} tick={TICK} width={44} domain={yDomain} tickFormatter={yTickFormatter} />
        <Tooltip
          content={<ChartTooltip formatValue={formatValue} formatLabel={formatLabel} />}
          cursor={{ stroke: chartColors.axis }}
        />
        {series.map((entry, index) => {
          const color = entry.color ?? seriesColor(index);
          const shared = {
            dataKey: entry.key,
            name: entry.label,
            type: 'monotone',
            stroke: color,
            strokeWidth: 2,
            strokeLinecap: 'round',
            strokeLinejoin: 'round',
            dot: false,
            activeDot: { r: 5, fill: color, stroke: chartColors.surface, strokeWidth: 2 },
          };
          return variant === 'area' ? <Area key={entry.key} {...shared} fill={color} fillOpacity={0.1} /> : <Line key={entry.key} {...shared} />;
        })}
      </Chart>
    </ResponsiveContainer>
  );
}
