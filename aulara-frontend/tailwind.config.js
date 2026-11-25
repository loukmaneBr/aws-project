import colors from 'tailwindcss/colors.js';

/**
 * Design system — maps the CSS variables in src/styles/tokens.css to Tailwind utilities.
 * That file is the only place colour values live; no component may hard-code a hex value.
 *
 * Roles (each 50–900, plus `on` = the text colour that sits on that fill):
 *   primary    Ocean  #3366E6  buttons, links, active nav, hero overlay   ← re-themed per school
 *   secondary  Violet #7545C6  heading accents, gradients, plan / premium badges
 *   accent-1   Orchid #CF74B8  highlights, tags, avatars
 *   accent-2   Lime   #93E95C  positive highlights, progress, growth
 *   accent-3   Tangerine #E5521B  attention items, notifications, CTA highlights
 * Status colours (success / warning / danger / info) are a separate group on purpose.
 *
 * Values are `rgb(var(--x) / <alpha-value>)`, so opacity modifiers still work: bg-primary-500/85.
 *
 * Dark mode: `data-scheme="dark"` on <html> (screens only, so printouts stay light). The neutral `slate` ramp and
 * the `surface` colours are variables that the dark scheme swaps, so they flip with no `dark:` variant; light brand
 * tints get explicit `dark:` variants in the components. See the note in src/styles/tokens.css.
 *
 * @type {import('tailwindcss').Config}
 */
const STEPS = [50, 100, 200, 300, 400, 500, 600, 700, 800, 900];
const channel = (name) => `rgb(var(--${name}) / <alpha-value>)`;
const scale = (name, { on = false, steps = STEPS } = {}) => ({
  ...Object.fromEntries(steps.map((step) => [step, channel(`${name}-${step}`)])),
  DEFAULT: channel(`${name}-500`),
  ...(on ? { on: channel(`${name}-on`) } : {}),
});

export default {
  content: ['./index.html', './src/**/*.{js,jsx}'],
  darkMode: ['variant', ['@media screen { &:where([data-scheme="dark"], [data-scheme="dark"] *) }']],
  theme: {
    extend: {
      colors: {
        /** Neutrals — text, borders, muted fills. Inverted in dark mode. */
        slate: scale('slate', { steps: [...STEPS, 950] }),
        primary: scale('primary', { on: true }),
        secondary: scale('secondary', { on: true }),
        'accent-1': scale('accent-1', { on: true }),
        'accent-2': scale('accent-2', { on: true }),
        'accent-3': scale('accent-3', { on: true }),
        /** The fixed Aulara Ocean — never re-themed (platform logo, default swatch). */
        ocean: scale('ocean'),
        success: scale('success'),
        warning: scale('warning'),
        danger: scale('danger'),
        info: scale('info'),
        /** Text on a fill: `text-on-dark` (white) / `text-on-light` (slate-900). */
        on: { dark: channel('on-dark'), light: channel('on-light') },
        surface: { DEFAULT: channel('surface'), muted: channel('surface-muted') },
        /** Modal / drawer backdrop. */
        scrim: channel('scrim'),
      },
      /**
       * Colours a school can pick as its own primary (the picker also accepts any custom colour).
       * They deliberately avoid the shared hues (violet / orchid / lime / coral) so a re-themed school
       * still has a chart palette whose neighbouring series are easy to tell apart.
       */
      schoolThemes: {
        teal: colors.teal[600],
        emerald: colors.emerald[700],
        amber: colors.amber[700],
      },
      fontFamily: {
        sans: ['"Nunito Sans"', '"Noto Sans Arabic"', 'ui-sans-serif', 'system-ui', 'sans-serif'],
        display: ['Lexend', '"Nunito Sans"', '"Noto Sans Arabic"', 'ui-sans-serif', 'system-ui', 'sans-serif'],
      },
      /** Softer, rounder corners everywhere (the whole app uses these four steps). */
      borderRadius: {
        md: '0.5rem',
        lg: '0.75rem',
        xl: '1.125rem',
        '2xl': '1.5rem',
      },
      boxShadow: {
        soft: '0 1px 2px 0 rgb(var(--shadow) / 0.04), 0 4px 16px -4px rgb(var(--shadow) / 0.08)',
        'soft-lg': '0 2px 4px 0 rgb(var(--shadow) / 0.04), 0 18px 40px -14px rgb(var(--shadow) / 0.18)',
        nav: '0 1px 0 0 rgb(var(--shadow) / 0.05), 0 8px 24px -12px rgb(var(--shadow) / 0.12)',
        primary: '0 10px 24px -10px rgb(var(--primary-500) / 0.55)',
      },
      backgroundImage: {
        dots: 'radial-gradient(rgb(255 255 255 / 0.18) 1.5px, transparent 1.5px)',
        grid: 'linear-gradient(rgb(148 163 184 / 0.18) 1px, transparent 1px), linear-gradient(90deg, rgb(148 163 184 / 0.18) 1px, transparent 1px)',
      },
      keyframes: {
        'fade-in': { from: { opacity: '0' }, to: { opacity: '1' } },
        'fade-up': {
          from: { opacity: '0', transform: 'translateY(16px)' },
          to: { opacity: '1', transform: 'translateY(0)' },
        },
        'scale-in': {
          from: { opacity: '0', transform: 'scale(0.96)' },
          to: { opacity: '1', transform: 'scale(1)' },
        },
        'toast-in': {
          from: { opacity: '0', transform: 'translateY(10px) scale(0.98)' },
          to: { opacity: '1', transform: 'translateY(0) scale(1)' },
        },
      },
      animation: {
        'fade-in': 'fade-in 0.4s ease-out both',
        'fade-up': 'fade-up 0.6s cubic-bezier(0.16, 1, 0.3, 1) both',
        'scale-in': 'scale-in 0.18s ease-out both',
        'toast-in': 'toast-in 0.25s ease-out both',
      },
    },
  },
  plugins: [],
};
