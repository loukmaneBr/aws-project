/**
 * Class-name lookups for the brand palette and status colours.
 * Every value is a full Tailwind class string (so the JIT can see it) built from the design tokens —
 * never a raw colour.
 *
 * Contrast rules baked in here: tinted surfaces use a 50/100 background with 700/800 text (AA on every
 * palette); solid fills use their `on` colour (white on Ocean / Violet / Coral, dark slate on Orchid / Lime).
 */

/** Brand tones in palette order: Ocean, Violet, Orchid, Lime, Coral. */
export const BRAND_TONES = ['primary', 'secondary', 'accent-1', 'accent-2', 'accent-3'];

/** Status value → <Badge tone>. Status colours are separate from the brand palette. */
export const STATUS_TONE = {
  active: 'success',
  inactive: 'neutral',
  trial: 'info',
  suspended: 'danger',
  paid: 'success',
  pending: 'warning',
  overdue: 'danger',
  present: 'success',
  absent: 'danger',
  late: 'warning',
  excused: 'info',
  open: 'info',
  closed: 'neutral',
  on_leave: 'warning',
};

/** Tinted icon wells (StatCard, quick actions, activity feed). */
export const ICON_TONES = {
  primary: 'bg-primary-50 text-primary-700 dark:bg-primary-500/10 dark:text-primary-300',
  secondary: 'bg-secondary-50 text-secondary-700 dark:bg-secondary-500/10 dark:text-secondary-300',
  'accent-1': 'bg-accent-1-50 text-accent-1-700 dark:bg-accent-1-500/10 dark:text-accent-1-300',
  'accent-2': 'bg-accent-2-50 text-accent-2-700 dark:bg-accent-2-500/10 dark:text-accent-2-300',
  'accent-3': 'bg-accent-3-50 text-accent-3-700 dark:bg-accent-3-500/10 dark:text-accent-3-300',
  slate: 'bg-slate-100 text-slate-700',
};

/** Coloured top border on stat cards. */
export const TOP_BORDERS = {
  primary: 'border-t-primary-500',
  secondary: 'border-t-secondary-500',
  'accent-1': 'border-t-accent-1-500',
  'accent-2': 'border-t-accent-2-500',
  'accent-3': 'border-t-accent-3-500',
};

/**
 * Timetable / subject colouring: soft 100 background, deep text, 4px start border in the full colour.
 * (Text uses the 800 step rather than 600: 600 on a 100 tint is only ~3.4:1 for Ocean and ~3:1 for Lime.)
 * Assigned by subject position, so it is stable per school; eight subjects rotate through the five colours.
 */
export const SUBJECT_TONES = BRAND_TONES.map((tone) => ({
  primary: { chip: 'border-primary-500 bg-primary-100 text-primary-800 dark:bg-primary-500/15 dark:text-primary-200', dot: 'bg-primary-500' },
  secondary: { chip: 'border-secondary-500 bg-secondary-100 text-secondary-800 dark:bg-secondary-500/15 dark:text-secondary-200', dot: 'bg-secondary-500' },
  'accent-1': { chip: 'border-accent-1-500 bg-accent-1-100 text-accent-1-800 dark:bg-accent-1-500/15 dark:text-accent-1-200', dot: 'bg-accent-1-500' },
  'accent-2': { chip: 'border-accent-2-600 bg-accent-2-100 text-accent-2-800 dark:bg-accent-2-500/15 dark:text-accent-2-200', dot: 'bg-accent-2-600' },
  'accent-3': { chip: 'border-accent-3-500 bg-accent-3-100 text-accent-3-800 dark:bg-accent-3-500/15 dark:text-accent-3-200', dot: 'bg-accent-3-500' },
})[tone]);

/** Avatars and user initials rotate through the five colours (tinted, so initials stay AA). */
export const AVATAR_TONES = [
  'bg-primary-100 text-primary-800 dark:bg-primary-500/15 dark:text-primary-200',
  'bg-secondary-100 text-secondary-800 dark:bg-secondary-500/15 dark:text-secondary-200',
  'bg-accent-1-100 text-accent-1-800 dark:bg-accent-1-500/15 dark:text-accent-1-200',
  'bg-accent-2-100 text-accent-2-800 dark:bg-accent-2-500/15 dark:text-accent-2-200',
  'bg-accent-3-100 text-accent-3-800 dark:bg-accent-3-500/15 dark:text-accent-3-200',
];

/** School level → brand tone (used by the level badges on school cards). */
export const LEVEL_TONE = {
  Primary: 'primary',
  Middle: 'secondary',
  High: 'accent-1',
  Vocational: 'accent-2',
  Kindergarten: 'accent-3',
};

/** School level → chart series index, so a level keeps the same colour in badges and charts. */
export const LEVEL_SERIES = { Primary: 0, Middle: 1, High: 2, Vocational: 3, Kindergarten: 4 };

export function hashString(value = '') {
  let hash = 0;
  for (let i = 0; i < value.length; i++) hash = (hash * 31 + value.charCodeAt(i)) >>> 0;
  return hash;
}

/** Tone for a level; unknown (custom) levels rotate by name. */
export const levelTone = (name) => LEVEL_TONE[name] ?? BRAND_TONES[hashString(name) % BRAND_TONES.length];
export const levelSeriesIndex = (name) => LEVEL_SERIES[name] ?? hashString(name) % BRAND_TONES.length;
