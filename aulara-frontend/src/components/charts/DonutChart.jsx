import { Cell, Pie, PieChart, ResponsiveContainer, Tooltip } from 'recharts';
import { ChartTooltip } from './ChartParts';
import { chartColors, seriesColor } from '@/theme/chartTheme';

/**
 * Part-to-whole donut (use for ≤ 6 slices). data: [{ name, value, color? }].
 * Slices are separated by a 2px surface gap; the total sits in the hole.
 */
export function DonutChart({ data, centerValue, centerLabel, formatValue }) {
  return (
    <div className="relative h-full w-full">
      <ResponsiveContainer width="100%" height="100%">
        <PieChart>
          <Tooltip content={<ChartTooltip formatValue={formatValue} />} />
          <Pie
            data={data}
            dataKey="value"
            nameKey="name"
            innerRadius="66%"
            outerRadius="96%"
            paddingAngle={2}
            startAngle={90}
            endAngle={-270}
            stroke={chartColors.surface}
            strokeWidth={2}
            isAnimationActive={false}
          >
            {data.map((slice, index) => (
              <Cell key={slice.name} fill={slice.color ?? seriesColor(index)} />
            ))}
          </Pie>
        </PieChart>
      </ResponsiveContainer>
      {centerValue !== undefined && (
        <div className="pointer-events-none absolute inset-0 grid place-items-center">
          <div className="text-center">
            <p className="text-3xl font-semibold tracking-tight text-slate-900">{centerValue}</p>
            {centerLabel && <p className="mt-0.5 text-xs text-slate-500">{centerLabel}</p>}
          </div>
        </div>
      )}
    </div>
  );
}
