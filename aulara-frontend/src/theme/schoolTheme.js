import palette from 'virtual:tailwind-colors';
import { generateScale, pickOnColor, STEPS } from './scale';

/**
 * Per-school theming. A school's chosen colour replaces `primary` only — the CSS variables
 * --primary-50 … --primary-900 (and --primary-on) — while secondary, the accents and the status
 * colours stay the shared palette. The default is Aulara Ocean (defined in tokens.css).
 */

/** Preset colours from tailwind.config.js (`schoolThemes`): { teal: '#…', emerald: '#…', amber: '#…' }. */
export const SCHOOL_THEME_PRESETS = palette.schoolThemes;
export const PRESET_KEYS = Object.keys(SCHOOL_THEME_PRESETS);

/** The school's own colour as a hex string, or null for the default Ocean. */
export const schoolColor = (school) => school?.brandColor ?? SCHOOL_THEME_PRESETS[school?.theme] ?? null;

const cache = new Map();
/** Memoised scale for a hex colour. */
export function scaleFor(hex) {
  if (!cache.has(hex)) cache.set(hex, generateScale(hex));
  return cache.get(hex);
}

const root = () => document.documentElement;

export function applySchoolTheme(hex) {
  const { channels, on } = scaleFor(hex);
  for (const step of STEPS) root().style.setProperty(`--primary-${step}`, channels[step]);
  root().style.setProperty('--primary-on', on === 'dark' ? 'var(--on-dark)' : 'var(--on-light)');
}

export function clearSchoolTheme() {
  for (const step of STEPS) root().style.removeProperty(`--primary-${step}`);
  root().style.removeProperty('--primary-on');
}

/**
 * Inline style for a school's monogram — the school's own colour even when the page is themed
 * differently (e.g. the public school list). Returns null for the default Ocean.
 */
export function monogramStyle(school) {
  const hex = schoolColor(school);
  if (!hex) return null;
  const { rgb } = scaleFor(hex);
  const { on } = pickOnColor(rgb[700]);
  return { backgroundColor: `rgb(${rgb[700].join(' ')})`, color: on === 'dark' ? 'rgb(var(--on-dark))' : 'rgb(var(--on-light))' };
}
