/**
 * Colour helpers for per-school theming: turn one chosen colour into a 50–900 scale.
 * The chosen colour becomes the 500 step exactly; lighter steps are tints, darker steps are shades of
 * the same hue. Output is "R G B" channel strings, the format the CSS variables use.
 */
export const STEPS = [50, 100, 200, 300, 400, 500, 600, 700, 800, 900];

// How far each step moves from the base lightness (towards near-white, or towards black).
const TINT_WEIGHT = { 50: 0.92, 100: 0.84, 200: 0.68, 300: 0.5, 400: 0.28 };
const SHADE_FACTOR = { 600: 0.82, 700: 0.66, 800: 0.52, 900: 0.38 };

export function hexToRgb(hex) {
  const clean = hex.replace('#', '');
  const full = clean.length === 3 ? [...clean].map((c) => c + c).join('') : clean;
  return [0, 2, 4].map((i) => parseInt(full.slice(i, i + 2), 16));
}

function rgbToHsl([r, g, b]) {
  const [rn, gn, bn] = [r, g, b].map((v) => v / 255);
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const delta = max - min;
  const l = (max + min) / 2;
  let h = 0;
  let s = 0;
  if (delta) {
    s = delta / (1 - Math.abs(2 * l - 1));
    if (max === rn) h = 60 * (((gn - bn) / delta) % 6);
    else if (max === gn) h = 60 * ((bn - rn) / delta + 2);
    else h = 60 * ((rn - gn) / delta + 4);
  }
  return [(h + 360) % 360, s * 100, l * 100];
}

function hslToRgb(h, s, l) {
  const sn = s / 100;
  const ln = l / 100;
  const k = (n) => (n + h / 30) % 12;
  const a = sn * Math.min(ln, 1 - ln);
  const f = (n) => ln - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  return [f(0), f(8), f(4)].map((v) => Math.round(v * 255));
}

export function luminance([r, g, b]) {
  const [rl, gl, bl] = [r, g, b].map((v) => {
    const c = v / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * rl + 0.7152 * gl + 0.0722 * bl;
}

export const contrastRatio = (a, b) => {
  const [lighter, darker] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (lighter + 0.05) / (darker + 0.05);
};

const WHITE_LUMINANCE = 1;
const DARK_TEXT_LUMINANCE = 0.0086; // slate-900

const contrastAgainst = (rgb, textLuminance) => {
  const l = luminance(rgb);
  const [hi, lo] = l > textLuminance ? [l, textLuminance] : [textLuminance, l];
  return (hi + 0.05) / (lo + 0.05);
};

/**
 * Which text colour to put on a fill: white if it reaches AA (4.5:1), otherwise dark slate if that does,
 * otherwise whichever is stronger. Returns 'dark' (white text) or 'light' (dark text), matching --on-dark / --on-light.
 */
export function pickOnColor(rgb) {
  const white = contrastAgainst(rgb, WHITE_LUMINANCE);
  const dark = contrastAgainst(rgb, DARK_TEXT_LUMINANCE);
  if (white >= 4.5) return { on: 'dark', ratio: white };
  if (dark >= 4.5) return { on: 'light', ratio: dark };
  return white >= dark ? { on: 'dark', ratio: white } : { on: 'light', ratio: dark };
}

/** @returns {{ channels: Record<number,string>, rgb: Record<number,number[]>, on: 'dark'|'light', onRatio: number }} */
export function generateScale(hex) {
  const base = hexToRgb(hex);
  const [h, s, l] = rgbToHsl(base);
  const rgb = {};
  for (const step of STEPS) {
    if (step === 500) rgb[step] = base;
    else if (step < 500) rgb[step] = hslToRgb(h, s, l + (98 - l) * TINT_WEIGHT[step]);
    else rgb[step] = hslToRgb(h, s, l * SHADE_FACTOR[step]);
  }
  const channels = Object.fromEntries(STEPS.map((step) => [step, rgb[step].join(' ')]));
  const { on, ratio } = pickOnColor(base);
  return { channels, rgb, on, onRatio: ratio };
}
