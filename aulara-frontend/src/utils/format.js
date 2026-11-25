import { parseISO } from './dates';

// Arabic keeps Latin digits so figures stay consistent across the dashboards.
const LOCALES = { en: 'en-GB', fr: 'fr-FR', ar: 'ar-u-nu-latn' };
const locale = (lang) => LOCALES[lang] ?? LOCALES.en;

const toDate = (value) => (typeof value === 'string' && value.length === 10 ? parseISO(value) : new Date(value));

export function formatDate(value, lang = 'en', options = { day: 'numeric', month: 'short', year: 'numeric' }) {
  if (!value) return '—';
  return new Intl.DateTimeFormat(locale(lang), options).format(toDate(value));
}

export const formatDateTime = (value, lang = 'en') =>
  formatDate(value, lang, { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });

export const formatMonth = (value, lang = 'en') => formatDate(value, lang, { month: 'short' });

export const formatWeekday = (value, lang = 'en') => formatDate(value, lang, { weekday: 'long', day: 'numeric', month: 'long' });

/** Money in `currency` (an ISO code the server sent). With no currency known the bare amount is shown — one is never guessed. */
export function formatCurrency(amount, currency, lang = 'en') {
  return new Intl.NumberFormat(locale(lang), {
    ...(currency ? { style: 'currency', currency } : {}),
    // Whole amounts stay whole ("DZD 15,000"); an amount with cents shows them ("DZD 66.66"), because rounding money on a
    // money screen is wrong (a 200 plan split in three is 66.66 + 66.66 + 66.68, not 67 + 67 + 67).
    minimumFractionDigits: 0,
    maximumFractionDigits: 2,
  }).format(amount ?? 0);
}

export const formatNumber = (value, lang = 'en', digits = 0) =>
  new Intl.NumberFormat(locale(lang), { maximumFractionDigits: digits, minimumFractionDigits: digits }).format(value ?? 0);

export const formatCompact = (value, lang = 'en') =>
  new Intl.NumberFormat(locale(lang), { notation: 'compact', maximumFractionDigits: 1 }).format(value ?? 0);

export const formatPercent = (value, lang = 'en', digits = 0) => `${formatNumber(value, lang, digits)}%`;

export function relativeTime(value, lang = 'en') {
  const diffSeconds = (new Date(value).getTime() - Date.now()) / 1000;
  const formatter = new Intl.RelativeTimeFormat(locale(lang), { numeric: 'auto' });
  const steps = [
    ['day', 86400],
    ['hour', 3600],
    ['minute', 60],
  ];
  for (const [unit, seconds] of steps) {
    if (Math.abs(diffSeconds) >= seconds) return formatter.format(Math.round(diffSeconds / seconds), unit);
  }
  return formatter.format(0, 'minute');
}

export function initials(name = '') {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (!parts.length) return '?';
  return (parts[0][0] + (parts.length > 1 ? parts[parts.length - 1][0] : '')).toUpperCase();
}

export const slugify = (value = '') =>
  value
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
