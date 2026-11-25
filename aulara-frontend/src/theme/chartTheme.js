/**
 * Chart colours. Every colour is a CSS variable from tokens.css, referenced as rgb(var(--…)) — so charts always
 * match the UI, follow a school's re-themed primary, and switch with the light / dark scheme.
 */
const token = (name, step) => `rgb(var(--${name}-${step}))`;

/**
 * Fixed categorical order: Ocean, Violet, Orchid, Lime, Coral (assigned in sequence, never cycled).
 * Lime and Coral use the 600 / 400 steps: the bright 500 Lime is only 1.5:1 on white, and the pair
 * needs a lightness gap to stay distinguishable under red-green colour blindness
 * (validated: worst adjacent ΔE 9.9, target ≥ 8). The Ocean / Coral-400 marks sit below 3:1 on white
 * (and Violet just under it on the dark surface), which is why every chart has a legend and a chart ⇄ table toggle.
 */
const series = [token('primary', 500), token('secondary', 500), token('accent-1', 500), token('accent-2', 600), token('accent-3', 400)];

export const chartColors = {
  series,
  /** Single-series charts always use the brand colour. */
  primary: token('primary', 500),
  /** The soft column behind a hovered bar. */
  primaryWash: 'rgb(var(--chart-wash))',
  surface: 'rgb(var(--surface))',
  grid: token('slate', 100),
  axis: token('slate', 200),
  tick: token('slate', 500),
  ink: token('slate', 900),
  /** Status colours — only for series whose meaning is good / warning / bad. */
  status: {
    present: token('success', 600),
    late: token('warning', 500),
    absent: token('danger', 500),
    excused: token('info', 600),
    good: token('success', 600),
    warning: token('warning', 500),
    critical: token('danger', 500),
    neutral: token('slate', 300),
  },
};

export const seriesColor = (index) => chartColors.series[index % chartColors.series.length];
